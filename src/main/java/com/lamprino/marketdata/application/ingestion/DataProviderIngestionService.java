package com.lamprino.marketdata.application.ingestion;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DataProviderIngestionService {

    private final List<DataProviderAdapter> adapters;
    private final DataProviderIngestionRepository repository;
    private final Clock clock;

    public DataProviderIngestionService(
            List<DataProviderAdapter> adapters,
            DataProviderIngestionRepository repository,
            Clock clock) {
        this.adapters = List.copyOf(adapters);
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public DataProviderIngestionReport ingest(
            String providerCode, List<ProviderDataRequest> requests, Set<IngestionDataType> dataTypes) {
        var matches = adapters.stream().filter(adapter -> providerCode.equals(adapter.providerCode())).toList();
        if (matches.size() != 1) {
            throw new IllegalArgumentException("Expected one adapter for provider " + providerCode);
        }
        var adapter = matches.getFirst();
        List<DataProviderIngestionReport.Winner> winners = new ArrayList<>();
        for (ProviderDataRequest request : requests) {
            for (IngestionDataType dataType : dataTypes) {
                ingestDataType(request, dataType, adapter, winners);
            }
        }
        return new DataProviderIngestionReport(List.copyOf(winners));
    }

    private void ingestDataType(
            ProviderDataRequest request,
            IngestionDataType dataType,
            DataProviderAdapter adapter,
            List<DataProviderIngestionReport.Winner> winners) {
        if (!adapter.supports(dataType)) {
            return;
        }
        int factCount = switch (dataType) {
            case OBSERVED_PRICES -> ingestObservedPrices(request, adapter);
            case DIVIDENDS -> ingestDividends(request, adapter);
            case CORPORATE_ACTIONS -> ingestCorporateActions(request, adapter);
        };
        if (factCount > 0) {
            winners.add(new DataProviderIngestionReport.Winner(
                    request.financialInstrumentId(), request.listingId(), dataType, adapter.providerCode(), factCount));
        }
    }

    @Transactional
    public void saveFinalWindow(UUID listingId, String provider, List<LocalDate> dates,
            List<NormalizedObservedPrice> prices) {
        validateObservedPrices(prices);
        var requested = Set.copyOf(dates);
        var seen = new HashSet<LocalDate>();
        for (var price : prices) {
            if (!requested.contains(price.date()) || !seen.add(price.date()) || !provider.equals(price.dataProvider())
                    || !"final".equals(price.status()) || price.adjustedClose() != null
                    || price.open() == null || price.high() == null || price.low() == null || price.close() == null
                    || price.volume() == null) {
                throw new IllegalArgumentException("Final window returned a duplicate or ineligible OHLCV fact");
            }
        }
        if (!prices.isEmpty()) {
            repository.saveObservedPrices(listingId, prices);
        }
    }

    private int ingestObservedPrices(ProviderDataRequest request, DataProviderAdapter adapter) {
        List<NormalizedObservedPrice> prices;
        try {
            prices = adapter.fetchObservedPrices(request);
        } catch (RuntimeException providerFailure) {
            return 0;
        }
        validateObservedPrices(prices);
        if (!prices.isEmpty()) {
            repository.saveObservedPrices(request.listingId(), prices);
        }
        return prices.size();
    }

    private int ingestDividends(ProviderDataRequest request, DataProviderAdapter adapter) {
        List<NormalizedDividend> dividends;
        try {
            dividends = adapter.fetchDividends(request);
        } catch (RuntimeException providerFailure) {
            return 0;
        }
        validateDividends(dividends);
        if (!dividends.isEmpty()) {
            repository.saveDividends(request.financialInstrumentId(), dividends);
        }
        return dividends.size();
    }

    private int ingestCorporateActions(ProviderDataRequest request, DataProviderAdapter adapter) {
        List<NormalizedCorporateAction> corporateActions;
        try {
            corporateActions = adapter.fetchCorporateActions(request);
        } catch (RuntimeException providerFailure) {
            return 0;
        }
        validateCorporateActions(corporateActions);
        if (!corporateActions.isEmpty()) {
            repository.saveCorporateActions(request.financialInstrumentId(), corporateActions);
        }
        return corporateActions.size();
    }

    private void validateObservedPrices(List<NormalizedObservedPrice> prices) {
        LocalDate today = LocalDate.now(clock);
        for (NormalizedObservedPrice price : prices) {
            if (price.date() == null || price.date().isAfter(today)) {
                throw new IllegalArgumentException("Observed Price date must not be in the future");
            }
            rejectNegative(price.open(), "Observed Price open must not be negative");
            rejectNegative(price.high(), "Observed Price high must not be negative");
            rejectNegative(price.low(), "Observed Price low must not be negative");
            rejectNegative(price.close(), "Observed Price close must not be negative");
            rejectNegative(price.adjustedClose(), "Observed Price adjusted close must not be negative");
            rejectNegative(price.volume(), "Observed Price volume must not be negative");
            requireProvenance(price.dataProvider(), price.retrievedAt());
        }
    }

    private void validateDividends(List<NormalizedDividend> dividends) {
        LocalDate today = LocalDate.now(clock);
        for (NormalizedDividend dividend : dividends) {
            if (dividend.exDate() == null || dividend.exDate().isAfter(today)) {
                throw new IllegalArgumentException("Dividend ex-date must not be in the future");
            }
            rejectNegative(dividend.amount(), "Dividend amount must not be negative");
            requireProvenance(dividend.dataProvider(), dividend.retrievedAt());
        }
    }

    private void validateCorporateActions(List<NormalizedCorporateAction> corporateActions) {
        LocalDate today = LocalDate.now(clock);
        for (NormalizedCorporateAction corporateAction : corporateActions) {
            if (corporateAction.effectiveDate() == null || corporateAction.effectiveDate().isAfter(today)) {
                throw new IllegalArgumentException("Corporate Action effective date must not be in the future");
            }
            requireProvenance(corporateAction.dataProvider(), corporateAction.retrievedAt());
        }
    }

    private void rejectNegative(BigDecimal value, String message) {
        if (value != null && value.signum() < 0) {
            throw new IllegalArgumentException(message);
        }
    }

    private void requireProvenance(String dataProvider, Object retrievedAt) {
        if (dataProvider == null || dataProvider.isBlank() || retrievedAt == null) {
            throw new IllegalArgumentException("Normalized facts require Data Provenance");
        }
    }
}
