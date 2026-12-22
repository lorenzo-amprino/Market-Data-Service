package com.lamprino.marketdata.persistence.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

import com.lamprino.marketdata.domain.model.FinancialInstrumentDetail;
import com.lamprino.marketdata.domain.model.FinancialInstrumentLookup;
import com.lamprino.marketdata.domain.model.FinancialInstrumentSummary;
import com.lamprino.marketdata.domain.model.ListingDetail;
import com.lamprino.marketdata.domain.model.ListingSummary;
import com.lamprino.marketdata.domain.model.VenueSummary;
import com.lamprino.marketdata.domain.repository.FinancialInstrumentCatalogRepository;

@Repository
class JdbcFinancialInstrumentCatalogRepository implements FinancialInstrumentCatalogRepository {

    @Nullable
    private final JdbcTemplate jdbcTemplate;

    private final Clock clock;

    JdbcFinancialInstrumentCatalogRepository(ObjectProvider<JdbcTemplate> jdbcTemplate, Clock clock) {
        this.jdbcTemplate = jdbcTemplate.getIfAvailable();
        this.clock = clock;
    }

    @Override
    public List<FinancialInstrumentSummary> search(String query, int limit, String type, String cfiGroup) {
        assertJdbcTemplateAvailable();
        String pattern = "%" + query.toLowerCase() + "%";
        List<FinancialInstrumentRow> instrumentRows = jdbcTemplate.query("""
                select distinct fi.id, fi.name, fi.instrument_type, fi.cfi_group, fi.isin, fi.status, fi.data_availability
                from financial_instrument fi
                left join listing l on l.financial_instrument_id = fi.id
                where (lower(fi.name) like ?
                   or lower(coalesce(fi.isin, '')) like ?
                   or lower(coalesce(fi.issuer, '')) like ?
                   or lower(coalesce(l.symbol, '')) like ?
                   or lower(coalesce(l.venue_code, '')) like ?)
                  and (?::text is null or fi.instrument_type = ?)
                  and (?::text is null or fi.cfi_group = ?)
                order by fi.name asc, fi.id asc
                limit ?
                """, this::mapInstrumentRow, pattern, pattern, pattern, pattern, pattern,
                type, type, cfiGroup, cfiGroup, limit);

        if (instrumentRows.isEmpty()) {
            return List.of();
        }

        Map<UUID, List<ListingSummary>> listingsByInstrumentId = listingsByInstrumentId(
                instrumentRows.stream().map(FinancialInstrumentRow::instrumentId).toList());
        return instrumentRows.stream()
                .map(row -> new FinancialInstrumentSummary(
                        row.instrumentId(),
                        row.name(),
                        row.instrumentType(),
                        row.cfiGroup(),
                        row.isin(),
                        row.status(),
                        row.dataAvailability(),
                        listingsByInstrumentId.getOrDefault(row.instrumentId(), List.of())))
                .toList();
    }

    @Override
    public Optional<FinancialInstrumentDetail> findById(UUID instrumentId) {
        assertJdbcTemplateAvailable();
        return jdbcTemplate.query("""
                select fi.id, fi.name, fi.instrument_type, fi.cfi_group, fi.isin, fi.issuer, fi.issuer_country, fi.status,
                       fi.data_availability, fi.data_availability_reason,
                       em.fund_manager, em.domicile_country, em.ter, em.replication,
                       em.distribution_policy, em.benchmark, em.index_provider,
                       bm.maturity_date, bm.coupon, bm.coupon_frequency, bm.currency_code as bond_currency_code,
                       bm.bond_type, case fi.instrument_type
                         when 'etf' then em.retrieved_at
                         when 'bond' then bm.retrieved_at
                       end as metadata_retrieved_at
                from financial_instrument fi
                left join etf_metadata em on em.financial_instrument_id = fi.id
                left join bond_metadata bm on bm.financial_instrument_id = fi.id
                where fi.id = ?
                """, (rs, rowNum) -> new FinancialInstrumentDetail(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("instrument_type"),
                        rs.getString("cfi_group"),
                        rs.getString("isin"),
                        rs.getString("issuer"),
                        rs.getString("issuer_country"),
                        rs.getString("status"),
                        rs.getString("data_availability"),
                        rs.getString("data_availability_reason"),
                        metadataFor(rs)).evaluateMetadata(
                                rs.getObject("metadata_retrieved_at", OffsetDateTime.class), clock.instant()), instrumentId)
                .stream()
                .findFirst();
    }

    @Override
    public boolean existsById(UUID instrumentId) {
        assertJdbcTemplateAvailable();
        Boolean exists = jdbcTemplate.queryForObject("""
                select exists(select 1 from financial_instrument where id = ?)
                """, Boolean.class, instrumentId);
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public List<ListingDetail> findListingsByInstrumentId(UUID instrumentId) {
        assertJdbcTemplateAvailable();
        return jdbcTemplate.query("""
                select l.id as listing_id, l.symbol, l.currency_code, l.status as listing_status,
                       (p.listing_id is not null) as is_primary, l.data_availability, l.data_availability_reason,
                       v.venue_code, v.name as venue_name, v.country, v.timezone, v.calendar_code
                from listing l
                join venue v on v.venue_code = l.venue_code
                left join attested_primary_listing p on p.listing_id = l.id
                where l.financial_instrument_id = ?
                order by l.venue_code asc, l.symbol asc
                """, (rs, rowNum) -> new ListingDetail(
                        rs.getObject("listing_id", UUID.class),
                        rs.getString("symbol"),
                        rs.getString("currency_code"),
                        rs.getString("listing_status"),
                        rs.getBoolean("is_primary"),
                        rs.getString("data_availability"),
                        rs.getString("data_availability_reason"),
                        new VenueSummary(
                                rs.getString("venue_code"),
                                rs.getString("venue_name"),
                                rs.getString("country"),
                                rs.getString("timezone"),
                                rs.getString("calendar_code"))), instrumentId);
    }

    @Override
    public Optional<FinancialInstrumentLookup> findByIsin(String isin) {
        assertJdbcTemplateAvailable();
        return jdbcTemplate.query("""
                select id, name, instrument_type, cfi_group, isin, status, data_availability
                from financial_instrument
                where isin = ?
                """, (rs, rowNum) -> new FinancialInstrumentLookup(
                        "isin",
                        mapInstrumentSummaryWithoutListings(rs),
                        null), isin)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<FinancialInstrumentLookup> findByVenueCodeAndSymbol(String venueCode, String symbol) {
        assertJdbcTemplateAvailable();
        return jdbcTemplate.query("""
                select fi.id, fi.name, fi.instrument_type, fi.cfi_group, fi.isin, fi.status, fi.data_availability,
                       l.id as listing_id, l.venue_code, l.symbol, l.currency_code, l.status as listing_status,
                       (p.listing_id is not null) as is_primary
                from listing l
                join financial_instrument fi on fi.id = l.financial_instrument_id
                left join attested_primary_listing p on p.listing_id = l.id
                where l.venue_code = ? and l.symbol = ?
                """, (rs, rowNum) -> new FinancialInstrumentLookup(
                        "venue_symbol",
                        mapInstrumentSummaryWithoutListings(rs),
                        mapListingSummary(rs)), venueCode, symbol)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<FinancialInstrumentLookup> findByProviderIdentifier(String providerCode, String providerIdentifier) {
        assertJdbcTemplateAvailable();
        return jdbcTemplate.query("""
                select fi.id, fi.name, fi.instrument_type, fi.cfi_group, fi.isin, fi.status, fi.data_availability,
                       l.id as listing_id, l.venue_code, l.symbol, l.currency_code, l.status as listing_status,
                       (p.listing_id is not null) as is_primary
                from provider_identifier pi
                left join listing l on l.id = pi.listing_id
                left join attested_primary_listing p on p.listing_id = l.id
                join financial_instrument fi on fi.id = coalesce(pi.financial_instrument_id, l.financial_instrument_id)
                where pi.provider_code = ? and pi.provider_identifier = ?
                """, (rs, rowNum) -> new FinancialInstrumentLookup(
                        "provider_identifier",
                        mapInstrumentSummaryWithoutListings(rs),
                        mapNullableListingSummary(rs)), providerCode, providerIdentifier)
                .stream()
                .findFirst();
    }

    private void assertJdbcTemplateAvailable() {
        if (jdbcTemplate == null) {
            throw new IllegalStateException("Financial Instrument catalog requires JDBC infrastructure");
        }
    }

    private FinancialInstrumentRow mapInstrumentRow(ResultSet rs, int rowNum) throws SQLException {
        return new FinancialInstrumentRow(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getString("instrument_type"),
                rs.getString("cfi_group"),
                rs.getString("isin"),
                rs.getString("status"),
                rs.getString("data_availability"));
    }

    private Map<String, Object> metadataFor(ResultSet rs) throws SQLException {
        return switch (rs.getString("instrument_type")) {
            case "etf" -> etfMetadata(rs);
            case "bond" -> bondMetadata(rs);
            default -> Map.of();
        };
    }

    private Map<String, Object> etfMetadata(ResultSet rs) throws SQLException {
        Map<String, Object> metadata = new LinkedHashMap<>();
        putIfPresent(metadata, "fund_manager", rs.getString("fund_manager"));
        putIfPresent(metadata, "domicile_country", rs.getString("domicile_country"));
        putIfPresent(metadata, "ter", rs.getBigDecimal("ter"));
        putIfPresent(metadata, "replication", rs.getString("replication"));
        putIfPresent(metadata, "distribution_policy", rs.getString("distribution_policy"));
        putIfPresent(metadata, "benchmark", rs.getString("benchmark"));
        putIfPresent(metadata, "index_provider", rs.getString("index_provider"));
        return metadata;
    }

    private Map<String, Object> bondMetadata(ResultSet rs) throws SQLException {
        Map<String, Object> metadata = new LinkedHashMap<>();
        putIfPresent(metadata, "maturity_date", rs.getObject("maturity_date"));
        putIfPresent(metadata, "coupon", rs.getBigDecimal("coupon"));
        putIfPresent(metadata, "coupon_frequency", rs.getString("coupon_frequency"));
        putIfPresent(metadata, "currency", rs.getString("bond_currency_code"));
        putIfPresent(metadata, "bond_type", rs.getString("bond_type"));
        return metadata;
    }

    private void putIfPresent(Map<String, Object> metadata, String key, Object value) {
        if (value != null) {
            metadata.put(key, value);
        }
    }

    private FinancialInstrumentSummary mapInstrumentSummaryWithoutListings(ResultSet rs) throws SQLException {
        return new FinancialInstrumentSummary(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getString("instrument_type"),
                rs.getString("cfi_group"),
                rs.getString("isin"),
                rs.getString("status"),
                rs.getString("data_availability"),
                List.of());
    }

    private ListingSummary mapListingSummary(ResultSet rs) throws SQLException {
        return new ListingSummary(
                rs.getObject("listing_id", UUID.class),
                rs.getString("venue_code"),
                rs.getString("symbol"),
                rs.getString("currency_code"),
                rs.getString("listing_status"),
                rs.getBoolean("is_primary"));
    }

    private ListingSummary mapNullableListingSummary(ResultSet rs) throws SQLException {
        UUID listingId = rs.getObject("listing_id", UUID.class);
        if (listingId == null) {
            return null;
        }
        return mapListingSummary(rs);
    }

    private Map<UUID, List<ListingSummary>> listingsByInstrumentId(List<UUID> instrumentIds) {
        Map<UUID, List<ListingSummary>> listingsByInstrumentId = new LinkedHashMap<>();
        for (UUID instrumentId : instrumentIds) {
            listingsByInstrumentId.put(instrumentId, new ArrayList<>());
        }

        jdbcTemplate.query("""
                select l.financial_instrument_id, l.id, l.venue_code, l.symbol, l.currency_code, l.status,
                       (p.listing_id is not null) as is_primary
                from listing l left join attested_primary_listing p on p.listing_id = l.id
                where l.financial_instrument_id = any (?::uuid[])
                order by venue_code asc, symbol asc
                """, rs -> {
                    UUID instrumentId = rs.getObject("financial_instrument_id", UUID.class);
                    listingsByInstrumentId.get(instrumentId).add(new ListingSummary(
                            rs.getObject("id", UUID.class),
                            rs.getString("venue_code"),
                            rs.getString("symbol"),
                            rs.getString("currency_code"),
                            rs.getString("status"),
                            rs.getBoolean("is_primary")));
                }, (Object) instrumentIds.toArray(UUID[]::new));

        return listingsByInstrumentId;
    }

    private record FinancialInstrumentRow(
            UUID instrumentId,
            String name,
            String instrumentType,
            String cfiGroup,
            String isin,
            String status,
            String dataAvailability) {
    }
}
