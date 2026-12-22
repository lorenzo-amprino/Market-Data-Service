package com.lamprino.marketdata.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public record LatestListingPrice(
        UUID listingId,
        UUID instrumentId,
        LocalDate date,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        BigDecimal adjustedClose,
        BigDecimal volume,
        String currency,
        String status,
        String dataAvailability,
        String dataAvailabilityReason,
        String dataProvider,
        OffsetDateTime retrievedAt) {

    public BigDecimal price() {
        return close;
    }

    public boolean hasObservedPrice() {
        return date != null;
    }

    public LatestListingPrice evaluate(MarketCalendar calendar) {
        LocalDate latestPossible = "final".equals(status) ? calendar.lastCompleted() : calendar.lastStarted();
        if (latestPossible == null || date.isAfter(latestPossible)) {
            return withoutValue("unavailable", "market_calendar_unavailable");
        }
        if (calendar.expectedFinal() == null) {
            if (!date.equals(latestPossible)) {
                return withoutValue("unavailable", "market_calendar_unavailable");
            }
        } else if (date.isBefore(calendar.expectedFinal())) {
            return withoutValue("stale", "missing_expected_price");
        }
        return new LatestListingPrice(listingId, instrumentId, date, open, high, low, close, adjustedClose,
                volume, currency, status, "available", null, dataProvider, retrievedAt);
    }

    private LatestListingPrice withoutValue(String availability, String reason) {
        return new LatestListingPrice(listingId, instrumentId, null, null, null, null, null, null, null,
                currency, null, availability, reason, null, null);
    }
}
