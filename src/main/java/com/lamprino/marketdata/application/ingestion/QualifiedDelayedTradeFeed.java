package com.lamprino.marketdata.application.ingestion;

import java.time.Instant;
import java.util.UUID;

/** Register only for verified Listing scope and latest delayed-trade semantics. */
public interface QualifiedDelayedTradeFeed {
    String providerCode();

    /** UTC schedule based on measured delivery cadence. Use "-" to disable it. */
    String cron();

    /** Determine scope from local facts without contacting the source. */
    boolean supports(UUID listingId);

    /**
     * Refresh the Listing using at most one upstream request. Apply corrections and cancellations
     * atomically and idempotently; throwing a transient provider failure allows retry.
     */
    void refresh(UUID listingId, Instant now);
}
