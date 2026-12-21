package com.lamprino.marketdata.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record FinancialInstrumentDetail(
        UUID instrumentId,
        String name,
        String instrumentType,
        String cfiGroup,
        String isin,
        String issuer,
        String issuerCountry,
        String status,
        String dataAvailability,
        String dataAvailabilityReason,
        Map<String, Object> metadata) {
    private static final Duration METADATA_TOLERANCE = Duration.ofDays(7);

    public FinancialInstrumentDetail evaluateMetadata(OffsetDateTime retrievedAt, Instant now) {
        if (retrievedAt == null || !retrievedAt.toInstant().isBefore(now.minus(METADATA_TOLERANCE))
                || !"available".equals(dataAvailability)) {
            return this;
        }
        return new FinancialInstrumentDetail(instrumentId, name, instrumentType, cfiGroup, isin, issuer, issuerCountry,
                status, "stale", "stale_metadata", null);
    }
}
