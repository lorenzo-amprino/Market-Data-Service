package com.lamprino.marketdata.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record Dividend(
        LocalDate exDate,
        LocalDate paymentDate,
        BigDecimal amount,
        String currency,
        String dataProvider,
        OffsetDateTime retrievedAt) {
}
