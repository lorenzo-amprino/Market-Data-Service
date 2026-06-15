package com.lamprino.marketdata.application.ingestion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record NormalizedDividend(
        LocalDate exDate,
        LocalDate paymentDate,
        BigDecimal amount,
        String currency,
        String dataProvider,
        OffsetDateTime retrievedAt) {
}
