package com.lamprino.marketdata.persistence.jdbc;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

import com.lamprino.marketdata.domain.model.CorporateAction;
import com.lamprino.marketdata.domain.model.FinancialInstrumentCorporateActions;
import com.lamprino.marketdata.domain.repository.CorporateActionRepository;

@Repository
class JdbcCorporateActionRepository implements CorporateActionRepository {

    @Nullable
    private final JdbcTemplate jdbcTemplate;

    JdbcCorporateActionRepository(ObjectProvider<JdbcTemplate> jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate.getIfAvailable();
    }

    @Override
    public Optional<FinancialInstrumentCorporateActions> findByInstrumentId(UUID instrumentId, LocalDate from, LocalDate to) {
        assertJdbcTemplateAvailable();
        Optional<CorporateActionHeader> header = jdbcTemplate.query("""
                select id, data_availability, data_availability_reason
                from financial_instrument
                where id = ?
                """, (rs, rowNum) -> new CorporateActionHeader(
                rs.getObject("id", UUID.class),
                rs.getString("data_availability"),
                rs.getString("data_availability_reason")), instrumentId)
                .stream()
                .findFirst();

        return header.map(value -> new FinancialInstrumentCorporateActions(
                value.instrumentId(),
                value.dataAvailability(),
                value.dataAvailabilityReason(),
                "unavailable".equals(value.dataAvailability()) ? List.of() : findCorporateActions(instrumentId, from, to)));
    }

    private List<CorporateAction> findCorporateActions(UUID instrumentId, LocalDate from, LocalDate to) {
        return jdbcTemplate.query("""
                select effective_date, action_type, ratio_numerator, ratio_denominator, target_financial_instrument_id,
                       description, data_provider_code, retrieved_at
                from corporate_action
                where financial_instrument_id = ?
                  and effective_date >= ?
                  and effective_date <= ?
                order by effective_date asc, id asc
                """, (rs, rowNum) -> new CorporateAction(
                rs.getDate("effective_date").toLocalDate(),
                rs.getString("action_type"),
                rs.getBigDecimal("ratio_numerator"),
                rs.getBigDecimal("ratio_denominator"),
                rs.getObject("target_financial_instrument_id", UUID.class),
                rs.getString("description"),
                rs.getString("data_provider_code"),
                rs.getObject("retrieved_at", java.time.OffsetDateTime.class)), instrumentId, from, to);
    }

    private void assertJdbcTemplateAvailable() {
        if (jdbcTemplate == null) {
            throw new IllegalStateException("Corporate Action reads require JDBC infrastructure");
        }
    }

    private record CorporateActionHeader(
            UUID instrumentId,
            String dataAvailability,
            String dataAvailabilityReason) {
    }
}
