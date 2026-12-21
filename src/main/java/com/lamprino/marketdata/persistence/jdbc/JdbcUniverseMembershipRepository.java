package com.lamprino.marketdata.persistence.jdbc;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

import com.lamprino.marketdata.domain.model.UniverseMembership;
import com.lamprino.marketdata.domain.repository.UniverseMembershipRepository;

@Repository
class JdbcUniverseMembershipRepository implements UniverseMembershipRepository {

    private static final List<String> FINANCIAL_INSTRUMENT_MAINTENANCE_DATA_TYPES = List.of("reference_data");
    private static final List<String> LISTING_MAINTENANCE_DATA_TYPES = List.of(
            "final_daily_ohlcv", "latest_delayed_trade");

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
                        FINANCIAL_INSTRUMENT_MAINTENANCE_DATA_TYPES), instrumentId)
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
                        LISTING_MAINTENANCE_DATA_TYPES), listingId)
                .stream()
                .findFirst();
    }

    @Override
    public List<UUID> findEnrolledListingIds() {
        assertJdbcTemplateAvailable();
        return jdbcTemplate.queryForList("select id from listing where universe_member order by id", UUID.class);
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

    private void assertJdbcTemplateAvailable() {
        if (jdbcTemplate == null) {
            throw new IllegalStateException("Universe membership requires JDBC infrastructure");
        }
    }
}
