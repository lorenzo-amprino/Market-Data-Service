package com.lamprino.marketdata.application.ingestion;

import java.util.List;
import java.util.UUID;

public interface DataProviderIngestionRepository {

    void saveObservedPrices(UUID listingId, List<NormalizedObservedPrice> prices);

    void saveDividends(UUID financialInstrumentId, List<NormalizedDividend> dividends);

    void saveCorporateActions(UUID financialInstrumentId, List<NormalizedCorporateAction> corporateActions);
}
