package com.lamprino.marketdata.api.ingestion;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.lamprino.marketdata.application.ingestion.DataProviderIngestionReport;
import com.lamprino.marketdata.application.ingestion.DataProviderIngestionService;
import com.lamprino.marketdata.application.ingestion.IngestionDataType;
import com.lamprino.marketdata.application.ingestion.ProviderDataRequest;

@RestController
class ManualProviderIngestionController {

    private final DataProviderIngestionService service;

    ManualProviderIngestionController(DataProviderIngestionService service) {
        this.service = service;
    }

    @PostMapping("/ingestion/manual/observed-prices")
    @ResponseStatus(HttpStatus.ACCEPTED)
    DataProviderIngestionReport fetchObservedPrices(@RequestBody ManualObservedPriceRequest request) {
        request.validate();
        ProviderDataRequest providerRequest = new ProviderDataRequest(
                request.financialInstrumentId(),
                request.listingId(),
                request.providerIdentifier(),
                request.from(),
                request.to());
        return service.ingest(List.of(providerRequest), EnumSet.of(IngestionDataType.OBSERVED_PRICES));
    }

    record ManualObservedPriceRequest(
            @JsonProperty("financial_instrument_id") UUID financialInstrumentId,
            @JsonProperty("listing_id") UUID listingId,
            @JsonProperty("provider_identifier") String providerIdentifier,
            LocalDate from,
            LocalDate to) {

        void validate() {
            if (financialInstrumentId == null || listingId == null || providerIdentifier == null || providerIdentifier.isBlank()
                    || from == null || to == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "manual Observed Price ingestion requires instrument, Listing, Provider Identifier, and date range");
            }
            if (from.isAfter(to)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must be on or before to");
            }
        }
    }
}
