package com.lamprino.marketdata.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record AdjustedListingPrices(UUID listingId, UUID instrumentId, String currency, List<Bar> items) {

    public record Bar(LocalDate date, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close,
            BigDecimal volume, String ohlcAdjustmentBasis, String volumeTreatment, String methodology,
            String venueDifferences, String dataProvider, OffsetDateTime retrievedAt) {
    }
}
