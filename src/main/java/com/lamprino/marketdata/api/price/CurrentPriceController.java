package com.lamprino.marketdata.api.price;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.lamprino.marketdata.application.price.CurrentPriceService;
import com.lamprino.marketdata.domain.model.CurrentListingPrice;
import com.lamprino.marketdata.domain.model.CurrentListingPrice.Block;

@RestController
class CurrentPriceController {
    private final CurrentPriceService service;

    CurrentPriceController(CurrentPriceService service) {
        this.service = service;
    }

    @GetMapping("/listings/{listingId}/prices/current")
    CurrentPriceResponse listing(@PathVariable UUID listingId) {
        return service.forListing(listingId).map(CurrentPriceResponse::from)
                .orElseThrow(ListingPriceController.ListingNotFoundException::new);
    }

    @GetMapping("/instruments/{instrumentId}/prices/current")
    CurrentPricesResponse instrument(@PathVariable UUID instrumentId,
            @RequestParam(value = "listing_id", required = false) UUID listingId) {
        if (listingId != null) {
            CurrentListingPrice price = service.forInstrumentListing(instrumentId, listingId)
                    .orElseThrow(ListingPriceController.ListingNotFoundException::new);
            return new CurrentPricesResponse(List.of(CurrentPriceResponse.from(price)));
        }
        var prices = service.forInstrument(instrumentId).orElseThrow(InstrumentNotFoundException::new);
        return new CurrentPricesResponse(prices.stream().map(CurrentPriceResponse::from).toList());
    }

    record CurrentPricesResponse(List<CurrentPriceResponse> items) {
    }

    static class InstrumentNotFoundException extends RuntimeException {
    }

    record CurrentPriceResponse(
            @JsonProperty("instrument_id") UUID instrumentId,
            @JsonProperty("listing_id") UUID listingId,
            @JsonProperty("venue_code") String venueCode,
            String symbol,
            String currency,
            @JsonProperty("delayed_trade") DelayedTradeResponse delayedTrade,
            @JsonProperty("final_close") PriceBlockResponse finalClose) {

        static CurrentPriceResponse from(CurrentListingPrice current) {
            var listing = current.listing();
            return new CurrentPriceResponse(listing.instrumentId(), listing.listingId(), listing.venueCode(),
                    listing.symbol(), listing.currency(), DelayedTradeResponse.from(current.delayedTrade()),
                    PriceBlockResponse.from(current.finalClose()));
        }
    }

    record DelayedTradeResponse(
            @JsonUnwrapped PriceBlockResponse priceBlock,
            @JsonProperty("executed_at") OffsetDateTime executedAt) {

        static DelayedTradeResponse from(Block block) {
            var value = block.value();
            return new DelayedTradeResponse(PriceBlockResponse.from(block), value == null ? null : value.executedAt());
        }
    }

    record PriceBlockResponse(
            @JsonProperty("data_availability") String dataAvailability,
            @JsonProperty("data_availability_reason") String dataAvailabilityReason,
            BigDecimal price,
            @JsonProperty("session_date") LocalDate sessionDate,
            @JsonProperty("data_provider") String dataProvider,
            @JsonProperty("retrieved_at") OffsetDateTime retrievedAt) {

        static PriceBlockResponse from(Block block) {
            var value = block.value();
            if (value == null) {
                return new PriceBlockResponse(block.availability(), block.reason(), null, null, null, null);
            }
            return new PriceBlockResponse(block.availability(), block.reason(), value.price(), value.sessionDate(),
                    value.dataProvider(), value.retrievedAt());
        }
    }
}
