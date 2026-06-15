package com.lamprino.marketdata.provider.yahoo;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.lamprino.marketdata.application.ingestion.DataProviderAdapter;
import com.lamprino.marketdata.application.ingestion.IngestionDataType;
import com.lamprino.marketdata.application.ingestion.NormalizedCorporateAction;
import com.lamprino.marketdata.application.ingestion.NormalizedDividend;
import com.lamprino.marketdata.application.ingestion.NormalizedObservedPrice;
import com.lamprino.marketdata.application.ingestion.ProviderDataRequest;
import com.lamprino.marketdata.provider.common.DataProviderUnavailableException;

@Component
public class YahooFinanceDataProviderAdapter implements DataProviderAdapter {

    private static final String PROVIDER_CODE = "yahoo";

    private final RestTemplate restTemplate;
    private final YahooFinanceProviderProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public YahooFinanceDataProviderAdapter(
            RestTemplate restTemplate,
            YahooFinanceProviderProperties properties,
            ObjectMapper objectMapper,
            Clock clock) {
        this.restTemplate = restTemplate;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public String providerCode() {
        return PROVIDER_CODE;
    }

    @Override
    public boolean supports(IngestionDataType dataType) {
        return dataType == IngestionDataType.OBSERVED_PRICES;
    }

    @Override
    public List<NormalizedObservedPrice> fetchObservedPrices(ProviderDataRequest request) {
        try {
            String response = restTemplate.getForObject(observedPricesUri(request), String.class);
            if (response == null || response.isBlank()) {
                return List.of();
            }
            return parseObservedPrices(response, request);
        } catch (HttpStatusCodeException exception) {
            if (exception.getStatusCode() == HttpStatus.TOO_MANY_REQUESTS) {
                throw new DataProviderUnavailableException("Yahoo Finance rate limit response", exception);
            }
            throw new DataProviderUnavailableException("Yahoo Finance observed prices unavailable", exception);
        } catch (DataProviderUnavailableException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new DataProviderUnavailableException("Yahoo Finance observed prices unavailable", exception);
        } catch (Exception exception) {
            throw new DataProviderUnavailableException("Yahoo Finance observed prices unavailable", exception);
        }
    }

    @Override
    public List<NormalizedDividend> fetchDividends(ProviderDataRequest request) {
        return List.of();
    }

    @Override
    public List<NormalizedCorporateAction> fetchCorporateActions(ProviderDataRequest request) {
        return List.of();
    }

    private String observedPricesUri(ProviderDataRequest request) {
        return UriComponentsBuilder.fromUriString(properties.baseUrl())
                .pathSegment("v8", "finance", "chart", request.providerIdentifier())
                .queryParam("interval", "1d")
                .queryParam("period1", request.from().atStartOfDay().toEpochSecond(ZoneOffset.UTC))
                .queryParam("period2", request.to().plusDays(1).atStartOfDay().toEpochSecond(ZoneOffset.UTC))
                .queryParam("events", "history")
                .queryParam("includeAdjustedClose", "true")
                .build()
                .toUriString();
    }

    private List<NormalizedObservedPrice> parseObservedPrices(String response, ProviderDataRequest request) throws Exception {
        JsonNode chart = objectMapper.readTree(response).path("chart");
        JsonNode error = chart.path("error");
        if (!error.isMissingNode() && !error.isNull()) {
            throw new DataProviderUnavailableException("Yahoo Finance returned an error: " + error.toString());
        }
        JsonNode result = chart.path("result");
        if (!result.isArray() || result.isEmpty()) {
            return List.of();
        }
        JsonNode series = result.get(0);
        JsonNode timestamps = series.path("timestamp");
        JsonNode quote = first(series.path("indicators").path("quote"));
        JsonNode adjustedClose = first(series.path("indicators").path("adjclose")).path("adjclose");
        if (!timestamps.isArray() || quote.isMissingNode()) {
            return List.of();
        }

        OffsetDateTime retrievedAt = OffsetDateTime.now(clock);
        List<NormalizedObservedPrice> prices = new ArrayList<>();
        for (int index = 0; index < timestamps.size(); index++) {
            LocalDate date = Instant.ofEpochSecond(timestamps.get(index).asLong()).atZone(ZoneOffset.UTC).toLocalDate();
            if (date.isBefore(request.from()) || date.isAfter(request.to())) {
                continue;
            }
            BigDecimal close = decimalAt(quote.path("close"), index);
            if (close == null) {
                continue;
            }
            prices.add(new NormalizedObservedPrice(
                    date,
                    decimalAt(quote.path("open"), index),
                    decimalAt(quote.path("high"), index),
                    decimalAt(quote.path("low"), index),
                    close,
                    decimalAt(adjustedClose, index),
                    decimalAt(quote.path("volume"), index),
                    "final",
                    PROVIDER_CODE,
                    retrievedAt));
        }
        return prices;
    }

    private static JsonNode first(JsonNode array) {
        return array.isArray() && !array.isEmpty() ? array.get(0) : MissingNode.getInstance();
    }

    private static BigDecimal decimalAt(JsonNode array, int index) {
        if (!array.isArray() || index >= array.size() || array.get(index).isNull()) {
            return null;
        }
        return array.get(index).decimalValue();
    }
}
