package com.lamprino.marketdata.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public record CurrentListingPrice(Listing listing, Block delayedTrade, Block finalClose) {
    public record Listing(UUID instrumentId, UUID listingId, String venueCode, String symbol, String currency) {
    }

    public record Value(BigDecimal price, LocalDate sessionDate, String dataProvider,
                        OffsetDateTime retrievedAt, OffsetDateTime executedAt) {
    }

    public record Block(String availability, String reason, Value value) {
        public static Block available(Value value) {
            return new Block("available", null, value);
        }

        public static Block unavailable(String reason) {
            return new Block("unavailable", reason, null);
        }

        public static Block stale(String reason) {
            return new Block("stale", reason, null);
        }
    }
}
