package com.lamprino.marketdata.provider.alphavantage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lamprino.marketdata.application.ingestion.ProviderDataRequest;
import com.lamprino.marketdata.provider.common.DataProviderUnavailableException;

class AlphaVantageDataProviderAdapterTests {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-06-15T12:30:00Z"), ZoneOffset.UTC);
    private static final ProviderDataRequest REQUEST = new ProviderDataRequest(
            UUID.fromString("11111111-1111-1111-1111-111111111111"),
            UUID.fromString("22222222-2222-2222-2222-222222222222"),
            "IBM",
            LocalDate.parse("2026-05-01"),
            LocalDate.parse("2026-05-31"));

    private final RestTemplate restTemplate = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
    private final AlphaVantageDataProviderAdapter adapter = new AlphaVantageDataProviderAdapter(
            restTemplate,
            new AlphaVantageProviderProperties("https://www.alphavantage.co", "demo", "compact"),
            new ObjectMapper(),
            CLOCK);

    @Test
    void normalizesDailyAdjustedTimeSeriesWithDataProvenance() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/query?function=TIME_SERIES_DAILY_ADJUSTED")))
                .andRespond(withSuccess(alphaVantageResponse(), MediaType.APPLICATION_JSON));

        var prices = adapter.fetchObservedPrices(REQUEST);

        assertThat(adapter.providerCode()).isEqualTo("alpha_vantage");
        assertThat(prices).singleElement().satisfies(price -> {
            assertThat(price.date()).isEqualTo(LocalDate.parse("2026-05-29"));
            assertThat(price.open()).isEqualByComparingTo(new BigDecimal("100.1200"));
            assertThat(price.high()).isEqualByComparingTo(new BigDecimal("102.3400"));
            assertThat(price.low()).isEqualByComparingTo(new BigDecimal("99.0100"));
            assertThat(price.close()).isEqualByComparingTo(new BigDecimal("101.2300"));
            assertThat(price.adjustedClose()).isEqualByComparingTo(new BigDecimal("100.9900"));
            assertThat(price.volume()).isEqualByComparingTo(new BigDecimal("123456"));
            assertThat(price.status()).isEqualTo("final");
            assertThat(price.dataProvider()).isEqualTo("alpha_vantage");
            assertThat(price.retrievedAt()).isEqualTo(OffsetDateTime.parse("2026-06-15T12:30:00Z"));
        });
        server.verify();
    }

    @Test
    void surfacesAlphaVantageRateLimitAsProviderUnavailable() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/query?function=TIME_SERIES_DAILY_ADJUSTED")))
                .andRespond(withSuccess("{\"Note\":\"Thank you for using Alpha Vantage. Our standard API rate limit is 25 requests per day.\"}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adapter.fetchObservedPrices(REQUEST))
                .isInstanceOf(DataProviderUnavailableException.class)
                .hasMessageContaining("rate limit");
        server.verify();
    }

    private static String alphaVantageResponse() {
        return """
                {
                  "Meta Data": {"2. Symbol": "IBM"},
                  "Time Series (Daily)": {
                    "2026-05-29": {
                      "1. open": "100.1200",
                      "2. high": "102.3400",
                      "3. low": "99.0100",
                      "4. close": "101.2300",
                      "5. adjusted close": "100.9900",
                      "6. volume": "123456"
                    }
                  }
                }
                """;
    }
}
