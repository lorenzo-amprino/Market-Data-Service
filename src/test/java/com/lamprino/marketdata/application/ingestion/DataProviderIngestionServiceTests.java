package com.lamprino.marketdata.application.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class DataProviderIngestionServiceTests {

    private static final OffsetDateTime RETRIEVED_AT = OffsetDateTime.parse("2026-06-01T10:00:00Z");
    private static final ProviderDataRequest REQUEST = new ProviderDataRequest(
            UUID.fromString("11111111-1111-1111-1111-111111111111"),
            UUID.fromString("22222222-2222-2222-2222-222222222222"),
            "VWCE.DE",
            LocalDate.parse("2026-05-01"),
            LocalDate.parse("2026-05-31"));

    private final RecordingRepository repository = new RecordingRepository();
    private final Clock clock = Clock.fixed(Instant.parse("2026-06-15T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void usesOnlyTheSelectedProviderAndKeepsWinningDataProvenance() {
        FakeAdapter alphaVantage = FakeAdapter.alphaVantage().withPrices(price("alpha_vantage"));
        FakeAdapter yahoo = FakeAdapter.yahoo().withPrices(price("yahoo"));
        DataProviderIngestionService service = new DataProviderIngestionService(
                List.of(alphaVantage, yahoo), repository, clock);

        DataProviderIngestionReport report = service.ingest(
                "alpha_vantage", List.of(REQUEST), EnumSet.of(IngestionDataType.OBSERVED_PRICES));

        assertThat(alphaVantage.calls).containsExactly("OBSERVED_PRICES");
        assertThat(yahoo.calls).isEmpty();
        assertThat(repository.observedPrices).singleElement().satisfies(savedPrice -> {
            assertThat(savedPrice.dataProvider()).isEqualTo("alpha_vantage");
            assertThat(savedPrice.retrievedAt()).isEqualTo(RETRIEVED_AT);
        });
        assertThat(report.winners()).singleElement().satisfies(winner -> {
            assertThat(winner.dataProvider()).isEqualTo("alpha_vantage");
            assertThat(winner.dataType()).isEqualTo(IngestionDataType.OBSERVED_PRICES);
            assertThat(winner.factCount()).isEqualTo(1);
        });
    }

    @Test
    void leavesMissingFactsUnfilledWhenAnotherProviderHasData() {
        ProviderDataRequest secondRequest = new ProviderDataRequest(
                UUID.fromString("33333333-3333-3333-3333-333333333333"),
                UUID.fromString("44444444-4444-4444-4444-444444444444"),
                "MSFT", REQUEST.from(), REQUEST.to());
        FakeAdapter yahoo = FakeAdapter.yahoo()
                .withPricesFor(REQUEST.providerIdentifier(), List.of())
                .withDividendsFor(REQUEST.providerIdentifier(), List.of(dividend("yahoo")))
                .withPricesFor(secondRequest.providerIdentifier(), List.of(price("yahoo")))
                .withDividendsFor(secondRequest.providerIdentifier(), List.of());
        FakeAdapter alphaVantage = FakeAdapter.alphaVantage()
                .withPricesFor(REQUEST.providerIdentifier(), List.of(price("alpha_vantage")))
                .withDividendsFor(REQUEST.providerIdentifier(), List.of(dividend("alpha_vantage")))
                .withPricesFor(secondRequest.providerIdentifier(), List.of(price("alpha_vantage")))
                .withDividendsFor(secondRequest.providerIdentifier(), List.of(dividend("alpha_vantage")));
        DataProviderIngestionService service = new DataProviderIngestionService(
                List.of(alphaVantage, yahoo), repository, clock);

        DataProviderIngestionReport report = service.ingest(
                "yahoo", List.of(REQUEST, secondRequest),
                EnumSet.of(IngestionDataType.OBSERVED_PRICES, IngestionDataType.DIVIDENDS));

        assertThat(repository.observedPrices).extracting(NormalizedObservedPrice::dataProvider)
                .containsExactly("yahoo");
        assertThat(repository.dividends).extracting(NormalizedDividend::dataProvider)
                .containsExactly("yahoo");
        assertThat(alphaVantage.calls).isEmpty();
        assertThat(report.winners()).hasSize(2);
    }

    @Test
    void rejectsNegativePricesFutureDatesAndNegativeVolumeBeforeSaving() {
        assertInvalidPrice(new NormalizedObservedPrice(
                LocalDate.parse("2026-06-16"),
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE,
                null,
                BigDecimal.ONE,
                "final",
                "yahoo",
                RETRIEVED_AT), "future");
        assertInvalidPrice(new NormalizedObservedPrice(
                LocalDate.parse("2026-06-15"),
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE.negate(),
                null,
                BigDecimal.ONE,
                "final",
                "yahoo",
                RETRIEVED_AT), "close");
        assertInvalidPrice(new NormalizedObservedPrice(
                LocalDate.parse("2026-06-15"),
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE,
                null,
                BigDecimal.ONE.negate(),
                "final",
                "yahoo",
                RETRIEVED_AT), "volume");
        assertThat(repository.observedPrices).isEmpty();
    }

    private void assertInvalidPrice(NormalizedObservedPrice invalidPrice, String message) {
        FakeAdapter yahoo = FakeAdapter.yahoo().withPrices(invalidPrice);
        DataProviderIngestionService service = new DataProviderIngestionService(List.of(yahoo), repository, clock);

        assertThatThrownBy(() -> service.ingest("yahoo", List.of(REQUEST), EnumSet.of(IngestionDataType.OBSERVED_PRICES)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(message);
    }

    private static NormalizedObservedPrice price(String provider) {
        return new NormalizedObservedPrice(
                LocalDate.parse("2026-05-31"),
                new BigDecimal("10.00"),
                new BigDecimal("11.00"),
                new BigDecimal("9.00"),
                new BigDecimal("10.50"),
                null,
                new BigDecimal("1000"),
                "final",
                provider,
                RETRIEVED_AT);
    }

    private static NormalizedDividend dividend(String provider) {
        return new NormalizedDividend(
                LocalDate.parse("2026-05-15"),
                LocalDate.parse("2026-05-30"),
                new BigDecimal("0.25"),
                "EUR",
                provider,
                RETRIEVED_AT);
    }

    private static final class RecordingRepository implements DataProviderIngestionRepository {
        private final List<NormalizedObservedPrice> observedPrices = new ArrayList<>();
        private final List<NormalizedDividend> dividends = new ArrayList<>();
        private final List<NormalizedCorporateAction> corporateActions = new ArrayList<>();

        @Override
        public void saveObservedPrices(UUID listingId, List<NormalizedObservedPrice> prices) {
            observedPrices.addAll(prices);
        }

        @Override
        public void saveDividends(UUID financialInstrumentId, List<NormalizedDividend> dividends) {
            this.dividends.addAll(dividends);
        }

        @Override
        public void saveCorporateActions(UUID financialInstrumentId, List<NormalizedCorporateAction> corporateActions) {
            this.corporateActions.addAll(corporateActions);
        }
    }

    private static final class FakeAdapter implements DataProviderAdapter {
        private final String providerCode;
        private final List<String> calls = new ArrayList<>();
        private final java.util.Map<String, List<NormalizedObservedPrice>> pricesByIdentifier = new java.util.HashMap<>();
        private final java.util.Map<String, List<NormalizedDividend>> dividendsByIdentifier = new java.util.HashMap<>();

        private FakeAdapter(String providerCode) {
            this.providerCode = providerCode;
        }

        static FakeAdapter yahoo() {
            return new FakeAdapter("yahoo");
        }

        static FakeAdapter alphaVantage() {
            return new FakeAdapter("alpha_vantage");
        }

        FakeAdapter withPrices(NormalizedObservedPrice price) {
            return withPricesFor(REQUEST.providerIdentifier(), List.of(price));
        }

        FakeAdapter withPricesFor(String providerIdentifier, List<NormalizedObservedPrice> prices) {
            pricesByIdentifier.put(providerIdentifier, prices);
            return this;
        }

        FakeAdapter withDividendsFor(String providerIdentifier, List<NormalizedDividend> dividends) {
            dividendsByIdentifier.put(providerIdentifier, dividends);
            return this;
        }

        @Override
        public String providerCode() {
            return providerCode;
        }

        @Override
        public boolean supports(IngestionDataType dataType) {
            return true;
        }

        @Override
        public List<NormalizedObservedPrice> fetchObservedPrices(ProviderDataRequest request) {
            calls.add("OBSERVED_PRICES");
            return pricesByIdentifier.getOrDefault(request.providerIdentifier(), List.of());
        }

        @Override
        public List<NormalizedDividend> fetchDividends(ProviderDataRequest request) {
            calls.add("DIVIDENDS");
            return dividendsByIdentifier.getOrDefault(request.providerIdentifier(), List.of());
        }

        @Override
        public List<NormalizedCorporateAction> fetchCorporateActions(ProviderDataRequest request) {
            calls.add("CORPORATE_ACTIONS");
            return List.of();
        }
    }
}
