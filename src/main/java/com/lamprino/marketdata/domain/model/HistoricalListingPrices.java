package com.lamprino.marketdata.domain.model;

import java.util.List;
import java.util.UUID;

public record HistoricalListingPrices(
        UUID listingId,
        UUID instrumentId,
        String currency,
        String dataAvailability,
        String dataAvailabilityReason,
        List<ObservedListingPrice> items) {
}
