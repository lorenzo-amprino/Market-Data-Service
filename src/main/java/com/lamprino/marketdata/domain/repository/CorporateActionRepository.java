package com.lamprino.marketdata.domain.repository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import com.lamprino.marketdata.domain.model.FinancialInstrumentCorporateActions;

public interface CorporateActionRepository {

    Optional<FinancialInstrumentCorporateActions> findByInstrumentId(UUID instrumentId, LocalDate from, LocalDate to);
}
