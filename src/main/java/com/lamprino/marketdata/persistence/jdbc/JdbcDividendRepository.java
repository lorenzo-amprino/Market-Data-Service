package com.lamprino.marketdata.persistence.jdbc;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

import com.lamprino.marketdata.domain.model.Dividend;
import com.lamprino.marketdata.domain.model.FinancialInstrumentDividends;
import com.lamprino.marketdata.domain.repository.DividendRepository;

@Repository
class JdbcDividendRepository implements DividendRepository {

    @Nullable
    private final JdbcTemplate jdbcTemplate;

    JdbcDividendRepository(ObjectProvider<JdbcTemplate> jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate.getIfAvailable();
    }

    @Override
    public Optional<FinancialInstrumentDividends> findByInstrumentId(UUID instrumentId, LocalDate from, LocalDate to) {
        assertJdbcTemplateAvailable();
        Optional<DividendHeader> header = jdbcTemplate.query("""
                select id, data_availability, data_availability_reason
                from financial_instrument
                where id = ?
                """, (rs, rowNum) -> new DividendHeader(
                rs.getObject("id", UUID.class),
                rs.getString("data_availability"),
                rs.getString("data_availability_reason")), instrumentId)
                .stream()
                .findFirst();

        return header.map(value -> new FinancialInstrumentDividends(
                value.instrumentId(),
                value.dataAvailability(),
                value.dataAvailabilityReason(),
                "unavailable".equals(value.dataAvailability()) ? List.of() : findDividends(instrumentId, from, to)));
    }

    private List<Dividend> findDividends(UUID instrumentId, LocalDate from, LocalDate to) {
        return jdbcTemplate.query("""
                select ex_date, payment_date, amount, currency_code, data_provider_code, retrieved_at
                from dividend
                where financial_instrument_id = ?
                  and ex_date >= ?
                  and ex_date <= ?
                order by ex_date asc, payment_date asc nulls last, id asc
                """, (rs, rowNum) -> new Dividend(
                rs.getDate("ex_date").toLocalDate(),
                rs.getDate("payment_date") == null ? null : rs.getDate("payment_date").toLocalDate(),
                rs.getBigDecimal("amount"),
                rs.getString("currency_code"),
                rs.getString("data_provider_code"),
                rs.getObject("retrieved_at", java.time.OffsetDateTime.class)), instrumentId, from, to);
    }

    private void assertJdbcTemplateAvailable() {
        if (jdbcTemplate == null) {
            throw new IllegalStateException("Dividend reads require JDBC infrastructure");
        }
    }

    private record DividendHeader(
            UUID instrumentId,
            String dataAvailability,
            String dataAvailabilityReason) {
    }
}
