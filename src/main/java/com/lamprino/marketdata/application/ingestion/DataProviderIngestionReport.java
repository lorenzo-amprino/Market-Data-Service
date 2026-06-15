package com.lamprino.marketdata.application.ingestion;

import java.util.List;
import java.util.UUID;

public record DataProviderIngestionReport(List<Winner> winners) {

    public record Winner(
            UUID financialInstrumentId,
            UUID listingId,
            IngestionDataType dataType,
            String dataProvider,
            int factCount) {
    }
}
