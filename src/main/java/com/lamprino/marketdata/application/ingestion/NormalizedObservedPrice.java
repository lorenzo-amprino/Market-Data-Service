package com.lamprino.marketdata.application.ingestion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record NormalizedObservedPrice(
        LocalDate date,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        BigDecimal adjustedClose,
        BigDecimal volume,
        String status,
        String dataProvider,
        OffsetDateTime retrievedAt) {
}
