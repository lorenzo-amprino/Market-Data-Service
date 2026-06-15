package com.lamprino.marketdata.application.ingestion;

import java.time.LocalDate;
import java.util.UUID;

public record ProviderDataRequest(
        UUID financialInstrumentId,
        UUID listingId,
        String providerIdentifier,
        LocalDate from,
        LocalDate to) {
}
