package com.lamprino.marketdata.application.ingestion;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.lamprino.marketdata.domain.firds.FirdsCensus;
import com.lamprino.marketdata.domain.firds.FirdsListingEvidence.Batch;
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
        census.latest().ifPresent(full -> {
            var release = full.full().release();
            var batches = new ArrayList<Batch>();
            for (var source : enabled) {
                var evidence = calls.request(source.providerCode(),
                        () -> source.verify(full, sink -> census.readForReferenceMaintenance(release, sink)));
                batches.add(evidence);
            }
            reconciliation.reconcile(release, clock.instant(), batches);
        });
    }
}
