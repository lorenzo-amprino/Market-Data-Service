package com.lamprino.marketdata.application.ingestion;

import java.util.List;

public interface DataProviderAdapter {

    String providerCode();

    boolean supports(IngestionDataType dataType);

    List<NormalizedObservedPrice> fetchObservedPrices(ProviderDataRequest request);

    List<NormalizedDividend> fetchDividends(ProviderDataRequest request);

    List<NormalizedCorporateAction> fetchCorporateActions(ProviderDataRequest request);
}
