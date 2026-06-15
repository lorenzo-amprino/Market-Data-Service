package com.lamprino.marketdata.api.dividend;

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
import com.lamprino.marketdata.application.dividend.DividendService;
import com.lamprino.marketdata.domain.model.Dividend;
import com.lamprino.marketdata.domain.model.FinancialInstrumentDividends;

@RestController
class DividendController {

    private final DividendService service;

    DividendController(DividendService service) {
        this.service = service;
    }

    @GetMapping("/instruments/{instrumentId}/dividends")
    FinancialInstrumentDividendsResponse dividends(
            @PathVariable UUID instrumentId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.dividends(instrumentId, from, to)
                .map(FinancialInstrumentDividendsResponse::from)
                .orElseThrow(InstrumentNotFoundException::new);
    }

    record FinancialInstrumentDividendsResponse(
            @JsonProperty("instrument_id") UUID instrumentId,
            @JsonProperty("currency_policy") String currencyPolicy,
            @JsonProperty("data_availability") String dataAvailability,
            @JsonProperty("data_availability_reason") String dataAvailabilityReason,
            List<DividendResponse> items) {

        static FinancialInstrumentDividendsResponse from(FinancialInstrumentDividends dividends) {
            return new FinancialInstrumentDividendsResponse(
                    dividends.instrumentId(),
                    "native",
                    dividends.dataAvailability(),
                    dividends.dataAvailabilityReason(),
                    dividends.items().stream().map(DividendResponse::from).toList());
        }
    }

    record DividendResponse(
            @JsonProperty("ex_date") LocalDate exDate,
            @JsonProperty("payment_date") LocalDate paymentDate,
            BigDecimal amount,
            String currency,
            @JsonProperty("data_provider") String dataProvider,
            @JsonProperty("retrieved_at") OffsetDateTime retrievedAt) {

        static DividendResponse from(Dividend dividend) {
            return new DividendResponse(
                    dividend.exDate(),
                    dividend.paymentDate(),
                    dividend.amount(),
                    dividend.currency(),
                    dividend.dataProvider(),
                    dividend.retrievedAt());
        }
    }

    @ResponseStatus(HttpStatus.NOT_FOUND)
    static class InstrumentNotFoundException extends RuntimeException {
    }
}
