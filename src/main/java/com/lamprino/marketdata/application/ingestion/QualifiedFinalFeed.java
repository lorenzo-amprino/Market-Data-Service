package com.lamprino.marketdata.application.ingestion;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Register only for verified Listing, currency, session and unadjusted Final OHLCV coverage. */
public interface QualifiedFinalFeed {
    String providerCode();

    /** UTC schedule based on the qualified publication window. Use "-" to disable it. */
    String cron();

    /** Plan from local facts; latest is null when no new close is due. Windows run newest first. */
    Plan plan(UUID listingId, Instant now);

    /** Fetch only the requested dates, using at most one upstream request. */
    List<NormalizedObservedPrice> fetch(UUID listingId, List<LocalDate> dates);

    record Plan(LocalDate latest, List<List<LocalDate>> history) {
        public Plan {
            history = history.stream().map(List::copyOf).toList();
        }
    }
}
