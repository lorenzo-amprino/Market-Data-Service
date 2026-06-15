package com.lamprino.marketdata.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public record CorporateAction(
        LocalDate effectiveDate,
        String actionType,
        BigDecimal ratioNumerator,
        BigDecimal ratioDenominator,
        UUID targetInstrumentId,
        String description,
        String dataProvider,
        OffsetDateTime retrievedAt) {
}
