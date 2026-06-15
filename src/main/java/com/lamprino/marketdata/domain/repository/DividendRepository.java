package com.lamprino.marketdata.domain.repository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import com.lamprino.marketdata.domain.model.FinancialInstrumentDividends;

public interface DividendRepository {

    Optional<FinancialInstrumentDividends> findByInstrumentId(UUID instrumentId, LocalDate from, LocalDate to);
}
