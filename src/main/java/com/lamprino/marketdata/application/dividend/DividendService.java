package com.lamprino.marketdata.application.dividend;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.lamprino.marketdata.domain.model.FinancialInstrumentDividends;
import com.lamprino.marketdata.domain.repository.DividendRepository;

@Service
public class DividendService {

    private final DividendRepository repository;

    public DividendService(DividendRepository repository) {
        this.repository = repository;
    }

    public Optional<FinancialInstrumentDividends> dividends(UUID instrumentId, LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new InvalidDividendRequestException();
        }
        return repository.findByInstrumentId(instrumentId, from, to);
    }

    public static class InvalidDividendRequestException extends RuntimeException {
    }
}
