package com.lamprino.marketdata.domain.model;

import java.util.List;
import java.util.UUID;

public record FinancialInstrumentCorporateActions(
        UUID instrumentId,
        String dataAvailability,
        String dataAvailabilityReason,
        List<CorporateAction> items) {
}
