package com.lamprino.marketdata.provider.yahoo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestTemplate;
import org.springframework.test.web.client.MockRestServiceServer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lamprino.marketdata.application.ingestion.IngestionDataType;
import com.lamprino.marketdata.application.ingestion.ProviderDataRequest;
import com.lamprino.marketdata.provider.common.DataProviderUnavailableException;

class YahooFinanceDataProviderAdapterTests {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-06-15T12:30:00Z"), ZoneOffset.UTC);
    private static final ProviderDataRequest REQUEST = new ProviderDataRequest(
            UUID.fromString("11111111-1111-1111-1111-111111111111"),
            UUID.fromString("22222222-2222-2222-2222-222222222222"),
            "VWCE.DE",
            LocalDate.parse("2026-05-01"),
            LocalDate.parse("2026-05-31"));

    private final RestTemplate restTemplate = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
    private final YahooFinanceDataProviderAdapter adapter = new YahooFinanceDataProviderAdapter(
            restTemplate,
            new YahooFinanceProviderProperties("https://query1.finance.yahoo.com"),
            new ObjectMapper(),
            CLOCK);

    @Test
    void normalizesDailyObservedPricesWithDataProvenance() {
        long priceDateEpoch = LocalDate.parse("2026-05-29").atStartOfDay().toEpochSecond(ZoneOffset.UTC);
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/v8/finance/chart/VWCE.DE?")))
                .andRespond(withSuccess(yahooChartResponse(priceDateEpoch), MediaType.APPLICATION_JSON));

        var prices = adapter.fetchObservedPrices(REQUEST);

        assertThat(adapter.providerCode()).isEqualTo("yahoo");
        assertThat(adapter.supports(IngestionDataType.OBSERVED_PRICES)).isTrue();
        assertThat(prices).singleElement().satisfies(price -> {
            assertThat(price.date()).isEqualTo(LocalDate.parse("2026-05-29"));
            assertThat(price.open()).isEqualByComparingTo(new BigDecimal("100.12"));
            assertThat(price.high()).isEqualByComparingTo(new BigDecimal("102.34"));
            assertThat(price.low()).isEqualByComparingTo(new BigDecimal("99.01"));
            assertThat(price.close()).isEqualByComparingTo(new BigDecimal("101.23"));
            assertThat(price.adjustedClose()).isEqualByComparingTo(new BigDecimal("100.99"));
            assertThat(price.volume()).isEqualByComparingTo(new BigDecimal("123456"));
            assertThat(price.status()).isEqualTo("final");
            assertThat(price.dataProvider()).isEqualTo("yahoo");
            assertThat(price.retrievedAt()).isEqualTo(OffsetDateTime.parse("2026-06-15T12:30:00Z"));
        });
        server.verify();
    }

    @Test
    void surfacesYahooRateLimitAsProviderUnavailable() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/v8/finance/chart/VWCE.DE?")))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThatThrownBy(() -> adapter.fetchObservedPrices(REQUEST))
                .isInstanceOf(DataProviderUnavailableException.class)
                .hasMessageContaining("rate limit");
        server.verify();
    }

    private static String yahooChartResponse(long priceDateEpoch) {
        return """
                {
                  "chart": {
                    "result": [{
                      "timestamp": [%d],
                      "indicators": {
                        "quote": [{
                          "open": [100.12],
                          "high": [102.34],
                          "low": [99.01],
                          "close": [101.23],
                          "volume": [123456]
                        }],
                        "adjclose": [{"adjclose": [100.99]}]
                      }
                    }],
                    "error": null
                  }
                }
                """.formatted(priceDateEpoch);
    }
}
