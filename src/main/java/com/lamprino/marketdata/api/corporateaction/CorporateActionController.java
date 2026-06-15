package com.lamprino.marketdata.api.corporateaction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.lamprino.marketdata.application.corporateaction.CorporateActionService;
import com.lamprino.marketdata.domain.model.CorporateAction;
import com.lamprino.marketdata.domain.model.FinancialInstrumentCorporateActions;

@RestController
class CorporateActionController {

    private final CorporateActionService service;

    CorporateActionController(CorporateActionService service) {
        this.service = service;
    }

    @GetMapping("/instruments/{instrumentId}/corporate-actions")
    FinancialInstrumentCorporateActionsResponse corporateActions(
            @PathVariable UUID instrumentId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.corporateActions(instrumentId, from, to)
                .map(FinancialInstrumentCorporateActionsResponse::from)
                .orElseThrow(InstrumentNotFoundException::new);
    }

    record FinancialInstrumentCorporateActionsResponse(
            @JsonProperty("instrument_id") UUID instrumentId,
            @JsonProperty("data_availability") String dataAvailability,
            @JsonProperty("data_availability_reason") String dataAvailabilityReason,
            List<CorporateActionResponse> items) {

        static FinancialInstrumentCorporateActionsResponse from(FinancialInstrumentCorporateActions corporateActions) {
            return new FinancialInstrumentCorporateActionsResponse(
                    corporateActions.instrumentId(),
                    corporateActions.dataAvailability(),
                    corporateActions.dataAvailabilityReason(),
                    corporateActions.items().stream().map(CorporateActionResponse::from).toList());
        }
    }

    record CorporateActionResponse(
            @JsonProperty("effective_date") LocalDate effectiveDate,
            @JsonProperty("action_type") String actionType,
            @JsonProperty("ratio_numerator") BigDecimal ratioNumerator,
            @JsonProperty("ratio_denominator") BigDecimal ratioDenominator,
            @JsonProperty("target_instrument_id") UUID targetInstrumentId,
            String description,
            @JsonProperty("data_provider") String dataProvider,
            @JsonProperty("retrieved_at") OffsetDateTime retrievedAt) {

        static CorporateActionResponse from(CorporateAction corporateAction) {
            return new CorporateActionResponse(
                    corporateAction.effectiveDate(),
                    corporateAction.actionType(),
                    corporateAction.ratioNumerator(),
                    corporateAction.ratioDenominator(),
                    corporateAction.targetInstrumentId(),
                    corporateAction.description(),
                    corporateAction.dataProvider(),
                    corporateAction.retrievedAt());
        }
    }

    @ResponseStatus(HttpStatus.NOT_FOUND)
    static class InstrumentNotFoundException extends RuntimeException {
    }
}
