package com.lamprino.marketdata.api.price;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.format.annotation.DateTimeFormat;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.lamprino.marketdata.application.price.ListingPriceService;
import com.lamprino.marketdata.domain.model.AdjustedListingPrices;
import com.lamprino.marketdata.domain.model.HistoricalListingPrices;
import com.lamprino.marketdata.domain.model.LatestListingPrice;
import com.lamprino.marketdata.domain.model.ObservedListingPrice;

@RestController
class ListingPriceController {

    private final ListingPriceService service;

    ListingPriceController(ListingPriceService service) {
        this.service = service;
    }

    @GetMapping("/listings/{listingId}/prices/adjusted")
    AdjustedHistoryResponse adjusted(
            @PathVariable UUID listingId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(value = "interval", required = false) String interval) {
        return service.adjustedPrices(listingId, from, to, interval)
                .map(AdjustedHistoryResponse::from)
                .orElseThrow(ListingNotFoundException::new);
    }

    record AdjustedHistoryResponse(
            @JsonProperty("listing_id") UUID listingId,
            @JsonProperty("instrument_id") UUID instrumentId,
            String currency,
            @JsonProperty("data_availability") String dataAvailability,
            @JsonProperty("data_availability_reason") String dataAvailabilityReason,
            List<AdjustedBarResponse> items) {

        static AdjustedHistoryResponse from(AdjustedListingPrices prices) {
            boolean empty = prices.items().isEmpty();
            return new AdjustedHistoryResponse(prices.listingId(), prices.instrumentId(), prices.currency(),
                    empty ? "unavailable" : "available", empty ? "no_adjusted_price_history" : null,
                    prices.items().stream().map(AdjustedBarResponse::from).toList());
        }
    }

    record AdjustedBarResponse(
            LocalDate date, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close, BigDecimal volume,
            @JsonProperty("ohlc_adjustment_basis") String ohlcAdjustmentBasis,
            @JsonProperty("volume_treatment") String volumeTreatment,
            String methodology,
            @JsonProperty("venue_differences") String venueDifferences,
            @JsonProperty("data_provider") String dataProvider,
            @JsonProperty("retrieved_at") OffsetDateTime retrievedAt) {

        static AdjustedBarResponse from(AdjustedListingPrices.Bar bar) {
            return new AdjustedBarResponse(bar.date(), bar.open(), bar.high(), bar.low(), bar.close(), bar.volume(),
                    bar.ohlcAdjustmentBasis(), bar.volumeTreatment(), bar.methodology(), bar.venueDifferences(),
                    bar.dataProvider(), bar.retrievedAt());
        }
    }

    @GetMapping("/listings/{listingId}/prices")
    HistoricalListingPricesResponse historical(
            @PathVariable UUID listingId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(value = "interval", required = false) String interval) {
        return service.historicalPrices(listingId, from, to, interval)
                .map(HistoricalListingPricesResponse::from)
                .orElseThrow(ListingNotFoundException::new);
    }

    @GetMapping("/listings/{listingId}/prices/latest")
    LatestListingPriceResponse latest(
            @PathVariable UUID listingId,
            @RequestParam(value = "status", required = false) String status) {
        return service.latestPrice(listingId, status)
                .map(LatestListingPriceResponse::from)
                .orElseThrow(ListingNotFoundException::new);
    }

    @GetMapping("/instruments/{instrumentId}/prices/latest")
    LatestListingPriceResponse latestForInstrument(
            @PathVariable UUID instrumentId,
            @RequestParam(value = "status", required = false) String status) {
        return service.latestInstrumentPrice(instrumentId, status)
                .map(LatestListingPriceResponse::from)
                .orElseThrow(InstrumentNotFoundException::new);
    }

    @GetMapping("/instruments/{instrumentId}/prices")
    HistoricalListingPricesResponse historicalForInstrument(
            @PathVariable UUID instrumentId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(value = "interval", required = false) String interval) {
        return service.historicalInstrumentPrices(instrumentId, from, to, interval)
                .map(HistoricalListingPricesResponse::from)
                .orElseThrow(InstrumentNotFoundException::new);
    }

    record HistoricalListingPricesResponse(
            @JsonProperty("listing_id") UUID listingId,
            @JsonProperty("instrument_id") UUID instrumentId,
            String currency,
            @JsonProperty("data_availability") String dataAvailability,
            @JsonProperty("data_availability_reason") String dataAvailabilityReason,
            List<ObservedListingPriceResponse> items) {

        static HistoricalListingPricesResponse from(HistoricalListingPrices prices) {
            return new HistoricalListingPricesResponse(
                    prices.listingId(),
                    prices.instrumentId(),
                    prices.currency(),
                    prices.dataAvailability(),
                    prices.dataAvailabilityReason(),
                    prices.items().stream().map(ObservedListingPriceResponse::from).toList());
        }
    }

    record ObservedListingPriceResponse(
            LocalDate date,
            BigDecimal open,
            BigDecimal high,
            BigDecimal low,
            BigDecimal close,
            @JsonProperty("adjusted_close") BigDecimal adjustedClose,
            BigDecimal volume,
            String status,
            @JsonProperty("data_provider") String dataProvider,
            @JsonProperty("retrieved_at") OffsetDateTime retrievedAt) {

        static ObservedListingPriceResponse from(ObservedListingPrice price) {
            return new ObservedListingPriceResponse(
                    price.date(),
                    price.open(),
                    price.high(),
                    price.low(),
                    price.close(),
                    price.adjustedClose(),
                    price.volume(),
                    price.status(),
                    price.dataProvider(),
                    price.retrievedAt());
        }
    }

    record LatestListingPriceResponse(
            @JsonProperty("listing_id") UUID listingId,
            @JsonProperty("instrument_id") UUID instrumentId,
            LocalDate date,
            BigDecimal price,
            @JsonProperty("price_kind") String priceKind,
            BigDecimal open,
            BigDecimal high,
            BigDecimal low,
            BigDecimal close,
            @JsonProperty("adjusted_close") BigDecimal adjustedClose,
            BigDecimal volume,
            String currency,
            String status,
            @JsonProperty("data_availability") String dataAvailability,
            @JsonProperty("data_availability_reason") String dataAvailabilityReason,
            @JsonProperty("data_provider") String dataProvider,
            @JsonProperty("retrieved_at") OffsetDateTime retrievedAt) {

        static LatestListingPriceResponse from(LatestListingPrice price) {
            return new LatestListingPriceResponse(
                    price.listingId(),
                    price.instrumentId(),
                    price.date(),
                    price.price(),
                    price.hasObservedPrice() ? "close" : null,
                    price.open(),
                    price.high(),
                    price.low(),
                    price.close(),
                    price.adjustedClose(),
                    price.volume(),
                    price.currency(),
                    price.status(),
                    price.dataAvailability(),
                    price.dataAvailabilityReason(),
                    price.dataProvider(),
                    price.retrievedAt());
        }
    }

    @ResponseStatus(HttpStatus.NOT_FOUND)
    static class ListingNotFoundException extends RuntimeException {
    }

    @ResponseStatus(HttpStatus.NOT_FOUND)
    static class InstrumentNotFoundException extends RuntimeException {
    }
}
