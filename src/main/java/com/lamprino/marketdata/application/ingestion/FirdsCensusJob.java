package com.lamprino.marketdata.application.ingestion;

import java.time.Clock;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.lamprino.marketdata.domain.firds.FirdsCensus;
import com.lamprino.marketdata.domain.firds.FirdsSource;

@Component
public class FirdsCensusJob {
    private final FirdsSource source;
    private final FirdsCensus census;
    private final Clock clock;

    public FirdsCensusJob(FirdsSource source, FirdsCensus census, Clock clock) {
        this.source = source;
        this.census = census;
        this.clock = clock;
    }

    @Scheduled(cron = "${market-data.firds.cron:0 0 6 * * SUN}", zone = "UTC")
    public void run() {
        var full = source.latest();
        census.publish(new FirdsCensus.Snapshot(full, clock.instant()), sink -> source.read(full, sink));
    }
}
