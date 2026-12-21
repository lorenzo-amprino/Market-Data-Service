package com.lamprino.marketdata.application.ingestion;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.lamprino.marketdata.domain.firds.FirdsCensus;
import com.lamprino.marketdata.domain.firds.FirdsSource;

@Component
public class FirdsCensusJob {
    private static final Logger LOG = LoggerFactory.getLogger(FirdsCensusJob.class);
    private final FirdsSource source;
    private final FirdsCensus census;
    private final Clock clock;
    private final ProviderCalls calls;
    private final FirdsListingReconciliationJob listings;

    public FirdsCensusJob(FirdsSource source, FirdsCensus census, Clock clock, ProviderCalls calls,
            FirdsListingReconciliationJob listings) {
        this.calls = calls;
        this.source = source;
        this.census = census;
        this.clock = clock;
        this.listings = listings;
    }

    @Scheduled(cron = "${market-data.firds.cron:0 0 6 * * SUN}", zone = "UTC")
    public void run() {
        LOG.info("job=firds_full provider=esma status=started");
        var full = calls.retry("esma", source::latest);
        // A streamed transfer can already have emitted rows. Retry outside the publication transaction.
        calls.retry("esma", () -> {
            census.publish(new FirdsCensus.Snapshot(full, clock.instant()), sink -> source.read(full, sink));
            return null;
        });
        listings.run();
        LOG.info("job=firds_full provider=esma release={} status=finished", full.release());
    }
}
