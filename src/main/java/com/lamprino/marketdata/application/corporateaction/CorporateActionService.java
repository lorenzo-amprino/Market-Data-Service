package com.lamprino.marketdata.application.corporateaction;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.lamprino.marketdata.domain.model.FinancialInstrumentCorporateActions;
import com.lamprino.marketdata.domain.repository.CorporateActionRepository;

@Service
public class CorporateActionService {

    private final CorporateActionRepository repository;

    public CorporateActionService(CorporateActionRepository repository) {
        this.repository = repository;
    }

    public Optional<FinancialInstrumentCorporateActions> corporateActions(UUID instrumentId, LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new InvalidCorporateActionRequestException();
        }
        return repository.findByInstrumentId(instrumentId, from, to);
    }

    public static class InvalidCorporateActionRequestException extends RuntimeException {
    }
}
