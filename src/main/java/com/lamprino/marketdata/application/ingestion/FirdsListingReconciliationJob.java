package com.lamprino.marketdata.application.ingestion;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.lamprino.marketdata.domain.firds.FirdsCensus;
import com.lamprino.marketdata.domain.firds.FirdsListingEvidence.Lifecycle;
import com.lamprino.marketdata.domain.firds.FirdsListingEvidence.Line;
import com.lamprino.marketdata.domain.firds.FirdsListingEvidence.Primary;
import com.lamprino.marketdata.domain.firds.FirdsListingReconciliation;

@Component
public class FirdsListingReconciliationJob {
    private final FirdsCensus census;
    private final FirdsListingReconciliation reconciliation;
    private final List<QualifiedFirdsListingSource> sources;
    private final ProviderCalls calls;
    private final Clock clock;

    public FirdsListingReconciliationJob(FirdsCensus census, FirdsListingReconciliation reconciliation,
            List<QualifiedFirdsListingSource> sources, ProviderCalls calls, Clock clock) {
        this.census = census;
        this.reconciliation = reconciliation;
        this.sources = sources;
        this.calls = calls;
        this.clock = clock;
    }

    void run() {
        var enabled = sources.stream().filter(QualifiedFirdsListingSource::enabled).toList();
        if (enabled.isEmpty()) {
            return;
        }
        census.latest().ifPresent(full -> {
            var release = full.full().release();
            var lines = new ArrayList<Line>();
            var lifecycle = new ArrayList<Lifecycle>();
            var primary = new ArrayList<Primary>();
            for (var source : enabled) {
                var evidence = calls.request(source.providerCode(),
                        () -> source.verify(full, sink -> census.read(release, sink)));
                lines.addAll(evidence.lines());
                lifecycle.addAll(evidence.lifecycle());
                primary.addAll(evidence.primary());
            }
            reconciliation.reconcile(release, clock.instant(), lines, lifecycle, primary);
        });
    }
}
