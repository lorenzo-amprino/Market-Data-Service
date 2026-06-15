package com.lamprino.marketdata.persistence.jdbc;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

import com.lamprino.marketdata.domain.model.BackfillRequest;
import com.lamprino.marketdata.domain.model.UniverseMembership;
import com.lamprino.marketdata.domain.repository.UniverseMembershipRepository;

@Repository
class JdbcUniverseMembershipRepository implements UniverseMembershipRepository {

    private static final List<String> FINANCIAL_INSTRUMENT_MAINTENANCE_DATA_TYPES = List.of(
            "metadata", "dividend", "corporate_action");
    private static final List<String> LISTING_MAINTENANCE_DATA_TYPES = List.of("observed_price");

    @Nullable
    private final JdbcTemplate jdbcTemplate;

    JdbcUniverseMembershipRepository(ObjectProvider<JdbcTemplate> jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate.getIfAvailable();
    }

    @Override
    public Optional<UniverseMembership> findFinancialInstrumentMembership(UUID instrumentId) {
        assertJdbcTemplateAvailable();
        return jdbcTemplate.query("""
                select id, universe_member, data_availability, data_availability_reason
                from financial_instrument
                where id = ?
                """, (rs, rowNum) -> new UniverseMembership(
                        "financial_instrument",
                        rs.getObject("id", UUID.class),
                        rs.getBoolean("universe_member"),
                        rs.getString("data_availability"),
                        rs.getString("data_availability_reason"),
                        FINANCIAL_INSTRUMENT_MAINTENANCE_DATA_TYPES,
                        List.of()), instrumentId)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<UniverseMembership> findListingMembership(UUID listingId) {
        assertJdbcTemplateAvailable();
        return jdbcTemplate.query("""
                select id, universe_member, data_availability, data_availability_reason
                from listing
                where id = ?
                """, (rs, rowNum) -> new UniverseMembership(
                        "listing",
                        rs.getObject("id", UUID.class),
                        rs.getBoolean("universe_member"),
                        rs.getString("data_availability"),
                        rs.getString("data_availability_reason"),
                        LISTING_MAINTENANCE_DATA_TYPES,
                        List.of()), listingId)
                .stream()
                .findFirst();
    }

    @Override
    public boolean updateFinancialInstrumentMembership(UUID instrumentId, boolean member) {
        assertJdbcTemplateAvailable();
        return jdbcTemplate.update("""
                update financial_instrument
                set universe_member = ?, updated_at = ?
                where id = ?
                """, member, OffsetDateTime.now(), instrumentId) > 0;
    }

    @Override
    public boolean updateListingMembership(UUID listingId, boolean member) {
        assertJdbcTemplateAvailable();
        return jdbcTemplate.update("""
                update listing
                set universe_member = ?, updated_at = ?
                where id = ?
                """, member, OffsetDateTime.now(), listingId) > 0;
    }

    @Override
    public List<BackfillRequest> createPendingBackfills(
            String subjectType,
            UUID subjectId,
            List<String> dataTypes,
            LocalDate fromDate,
            LocalDate toDate) {
        assertJdbcTemplateAvailable();
        OffsetDateTime now = OffsetDateTime.now();
        return dataTypes.stream()
                .map(dataType -> createPendingBackfill(subjectType, subjectId, dataType, fromDate, toDate, now))
                .toList();
    }

    private BackfillRequest createPendingBackfill(
            String subjectType,
            UUID subjectId,
            String dataType,
            LocalDate fromDate,
            LocalDate toDate,
            OffsetDateTime now) {
        UUID requestId = UUID.randomUUID();
        return jdbcTemplate.query("""
                insert into backfill_request (
                  id, subject_type, subject_id, data_type, from_date, to_date, status,
                  allow_partial_history, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (subject_type, subject_id, data_type)
                  where status in ('pending', 'running')
                do update set updated_at = backfill_request.updated_at
                returning id, subject_type, subject_id, data_type, from_date, to_date, status, allow_partial_history
                """, (rs, rowNum) -> new BackfillRequest(
                        rs.getObject("id", UUID.class),
                        rs.getString("subject_type"),
                        rs.getObject("subject_id", UUID.class),
                        rs.getString("data_type"),
                        rs.getObject("from_date", LocalDate.class),
                        rs.getObject("to_date", LocalDate.class),
                        rs.getString("status"),
                        rs.getBoolean("allow_partial_history")),
                requestId, subjectType, subjectId, dataType, fromDate, toDate, "pending", true, now, now)
                .getFirst();
    }

    private void assertJdbcTemplateAvailable() {
        if (jdbcTemplate == null) {
            throw new IllegalStateException("Universe membership requires JDBC infrastructure");
        }
    }
}
