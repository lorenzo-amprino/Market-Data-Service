package com.lamprino.marketdata.domain.firds;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Consumer;

public interface FirdsCensus {
    record Snapshot(FirdsFull full, Instant retrievedAt) {}

    @FunctionalInterface
    interface Reports {
        void transferTo(Consumer<FirdsReport> sink);
    }

    void publish(Snapshot snapshot, Reports reports);

    Optional<Snapshot> latest();

    /** Read one immutable release in ISIN and trading MIC order. */
    void read(LocalDate release, Consumer<FirdsReport> sink);
}
