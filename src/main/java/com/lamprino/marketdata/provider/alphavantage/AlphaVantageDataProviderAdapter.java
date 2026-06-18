package com.lamprino.marketdata.provider.alphavantage;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lamprino.marketdata.application.ingestion.DataProviderAdapter;
import com.lamprino.marketdata.application.ingestion.IngestionDataType;
import com.lamprino.marketdata.application.ingestion.NormalizedCorporateAction;
import com.lamprino.marketdata.application.ingestion.NormalizedDividend;
import com.lamprino.marketdata.application.ingestion.NormalizedObservedPrice;
import com.lamprino.marketdata.application.ingestion.ProviderDataRequest;
import com.lamprino.marketdata.provider.common.DataProviderUnavailableException;

@Component
public class AlphaVantageDataProviderAdapter implements DataProviderAdapter {

    private static final String PROVIDER_CODE = "alpha_vantage";

    private final RestTemplate restTemplate;
    private final AlphaVantageProviderProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AlphaVantageDataProviderAdapter(
            RestTemplate restTemplate,
            AlphaVantageProviderProperties properties,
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
        if (properties.apiKey().isBlank()) {
            throw new DataProviderUnavailableException("Alpha Vantage API key is not configured");
        }
        try {
            String response = restTemplate.getForObject(observedPricesUri(request), String.class);
            if (response == null || response.isBlank()) {
                return List.of();
            }
            return parseObservedPrices(response, request);
        } catch (HttpStatusCodeException exception) {
            if (exception.getStatusCode() == HttpStatus.TOO_MANY_REQUESTS) {
                throw new DataProviderUnavailableException("Alpha Vantage rate limit response", exception);
            }
            throw new DataProviderUnavailableException("Alpha Vantage observed prices unavailable", exception);
        } catch (DataProviderUnavailableException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new DataProviderUnavailableException("Alpha Vantage observed prices unavailable", exception);
        } catch (Exception exception) {
            throw new DataProviderUnavailableException("Alpha Vantage observed prices unavailable", exception);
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
                .path("/query")
                .queryParam("function", "TIME_SERIES_DAILY_ADJUSTED")
                .queryParam("symbol", request.providerIdentifier())
                .queryParam("apikey", properties.apiKey())
                .queryParam("outputsize", properties.outputSize())
                .build()
                .toUriString();
    }

    private List<NormalizedObservedPrice> parseObservedPrices(String response, ProviderDataRequest request) throws Exception {
        JsonNode root = objectMapper.readTree(response);
        if (root.hasNonNull("Note") || root.hasNonNull("Information")) {
            throw new DataProviderUnavailableException("Alpha Vantage rate limit or informational response");
        }
        if (root.hasNonNull("Error Message")) {
            throw new DataProviderUnavailableException("Alpha Vantage returned an error: " + root.path("Error Message").asText());
        }
        JsonNode timeSeries = root.path("Time Series (Daily)");
        if (!timeSeries.isObject()) {
            return List.of();
        }
        OffsetDateTime retrievedAt = OffsetDateTime.now(clock);
        return StreamSupport.stream(timeSeries.properties().spliterator(), false)
                .map(entry -> toObservedPrice(entry, request, retrievedAt))
                .flatMap(List::stream)
                .sorted(Comparator.comparing(NormalizedObservedPrice::date))
                .toList();
    }

    private List<NormalizedObservedPrice> toObservedPrice(
            Map.Entry<String, JsonNode> entry,
            ProviderDataRequest request,
            OffsetDateTime retrievedAt) {
        LocalDate date = LocalDate.parse(entry.getKey());
        if (date.isBefore(request.from()) || date.isAfter(request.to())) {
            return List.of();
        }
        JsonNode values = entry.getValue();
        BigDecimal close = decimal(values, "4. close");
        if (close == null) {
            return List.of();
        }
        return List.of(new NormalizedObservedPrice(
                date,
                decimal(values, "1. open"),
                decimal(values, "2. high"),
                decimal(values, "3. low"),
                close,
                decimal(values, "5. adjusted close"),
                decimal(values, "6. volume"),
                "final",
                PROVIDER_CODE,
                retrievedAt));
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() || value.asText().isBlank() ? null : new BigDecimal(value.asText());
    }
}
