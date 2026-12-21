package com.lamprino.marketdata.persistence.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

import com.lamprino.marketdata.domain.model.AdjustedListingPrices;
import com.lamprino.marketdata.domain.model.HistoricalListingPrices;
import com.lamprino.marketdata.domain.model.LatestListingPrice;
import com.lamprino.marketdata.domain.model.ObservedListingPrice;
import com.lamprino.marketdata.domain.repository.ListingPriceRepository;

@Repository
class JdbcListingPriceRepository implements ListingPriceRepository {

    @Nullable
    private final JdbcTemplate jdbcTemplate;

    JdbcListingPriceRepository(ObjectProvider<JdbcTemplate> jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate.getIfAvailable();
    }

    @Override
    public Optional<LatestListingPrice> findLatestByListingId(UUID listingId, boolean finalOnly) {
        assertJdbcTemplateAvailable();
        return jdbcTemplate.query("""
                select l.id as listing_id, l.financial_instrument_id, l.currency_code,
                       l.data_availability, l.data_availability_reason,
                       op.price_date, op.open, op.high, op.low, op.close, op.adjusted_close,
                       op.volume, op.status as price_status, op.data_provider_code, op.retrieved_at
                from listing l
                left join lateral (
                  select price_date, open, high, low, close, adjusted_close, volume, status,
                         data_provider_code, retrieved_at
                  from observed_price
                  where listing_id = l.id
                    and (? = false or status = 'final')
                  order by price_date desc
                  limit 1
                ) op on true
                where l.id = ?
                """, (rs, rowNum) -> mapLatestListingPrice(rs, finalOnly), finalOnly, listingId)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<LatestListingPrice> findLatestByInstrumentId(UUID instrumentId, boolean finalOnly) {
        assertJdbcTemplateAvailable();
        Optional<PreferredListingDecision> decision = preferredListingDecision(instrumentId);
        if (decision.isEmpty()) {
            return Optional.empty();
        }
        PreferredListingDecision value = decision.get();
        if (value.listingId() == null) {
            return Optional.of(new LatestListingPrice(
                    null,
                    instrumentId,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    "unavailable",
                    value.dataAvailabilityReason(),
                    null,
                    null));
        }
        return findLatestByListingId(value.listingId(), finalOnly);
    }

    @Override
    public Optional<AdjustedListingPrices> findAdjustedByListingId(UUID listingId, LocalDate from, LocalDate to) {
        return listingHeader(listingId).map(header -> new AdjustedListingPrices(
                listingId, header.instrumentId(), header.currency(), findAdjustedBars(listingId, from, to)));
    }

    private List<AdjustedListingPrices.Bar> findAdjustedBars(UUID listingId, LocalDate from, LocalDate to) {
        return jdbcTemplate.query("""
                select price_date, open, high, low, close, volume, ohlc_adjustment_basis,
                       volume_treatment, methodology, venue_differences, data_provider_code, retrieved_at
                from adjusted_price
                where listing_id = ? and price_date between ? and ?
                order by price_date
                """, (rs, rowNum) -> new AdjustedListingPrices.Bar(
                rs.getObject("price_date", LocalDate.class),
                rs.getBigDecimal("open"),
                rs.getBigDecimal("high"),
                rs.getBigDecimal("low"),
                rs.getBigDecimal("close"),
                rs.getBigDecimal("volume"),
                rs.getString("ohlc_adjustment_basis"),
                rs.getString("volume_treatment"),
                rs.getString("methodology"),
                rs.getString("venue_differences"),
                rs.getString("data_provider_code"),
                rs.getObject("retrieved_at", java.time.OffsetDateTime.class)), listingId, from, to);
    }

    private Optional<ListingPriceHeader> listingHeader(UUID listingId) {
        assertJdbcTemplateAvailable();
        return jdbcTemplate.query("""
                select id as listing_id, financial_instrument_id, currency_code,
                       data_availability, data_availability_reason
                from listing
                where id = ?
                """, (rs, rowNum) -> new ListingPriceHeader(
                rs.getObject("listing_id", UUID.class),
                rs.getObject("financial_instrument_id", UUID.class),
                rs.getString("currency_code"),
                rs.getString("data_availability"),
                rs.getString("data_availability_reason")), listingId)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<HistoricalListingPrices> findHistoricalByListingId(UUID listingId, LocalDate from, LocalDate to) {
        return listingHeader(listingId).map(value -> new HistoricalListingPrices(
                value.listingId(),
                value.instrumentId(),
                value.currency(),
                value.dataAvailability(),
                value.dataAvailabilityReason(),
                findObservedPrices(listingId, from, to)));
    }

    @Override
    public Optional<HistoricalListingPrices> findHistoricalByInstrumentId(UUID instrumentId, LocalDate from, LocalDate to) {
        assertJdbcTemplateAvailable();
        Optional<PreferredListingDecision> decision = preferredListingDecision(instrumentId);
        if (decision.isEmpty()) {
            return Optional.empty();
        }
        PreferredListingDecision value = decision.get();
        if (value.listingId() == null) {
            return Optional.of(new HistoricalListingPrices(
                    null,
                    instrumentId,
                    null,
                    "unavailable",
                    value.dataAvailabilityReason(),
                    List.of()));
        }
        return findHistoricalByListingId(value.listingId(), from, to);
    }

    private Optional<PreferredListingDecision> preferredListingDecision(UUID instrumentId) {
        return jdbcTemplate.query("""
                with all_listings as (
                  select l.id, l.preferred, l.status,
                         nullif(btrim(l.symbol), '') is not null
                           and nullif(btrim(l.currency_code), '') is not null
                           and nullif(btrim(v.calendar_code), '') is not null as has_required_reference_data
                  from listing l
                  join venue v on v.venue_code = l.venue_code
                  where l.financial_instrument_id = ?
                ), active_listings as (
                  select * from all_listings where status = 'active'
                ), usable_listings as (
                  select * from active_listings where has_required_reference_data
                ), usable_preferred_listings as (
                  select * from usable_listings where preferred = true
                ), counts as (
                  select
                    (select count(*) from active_listings) as active_count,
                    (select count(*) from usable_listings) as usable_count,
                    (select count(*) from usable_preferred_listings) as usable_preferred_count,
                    exists(select 1 from all_listings where preferred = true) as has_preferred_marker
                )
                select fi.id as instrument_id,
                       case
                         when c.has_preferred_marker and c.usable_preferred_count = 0 then null
                         when c.usable_preferred_count = 1 then (select id from usable_preferred_listings limit 1)
                         when c.usable_preferred_count > 1 then null
                         when c.active_count = 0 then null
                         when c.usable_count = 0 then null
                         when c.usable_count = 1 then (select id from usable_listings limit 1)
                         else null
                       end as listing_id,
                       case
                         when c.has_preferred_marker and c.usable_preferred_count = 0 then 'primary_listing_unusable'
                         when c.usable_preferred_count > 1 then 'ambiguous_preferred_listing'
                         when c.usable_preferred_count = 1 then null
                         when c.active_count = 0 then 'no_active_listing'
                         when c.usable_count = 0 then 'preferred_listing_unusable'
                         when c.usable_count = 1 then null
                         else 'no_preferred_listing'
                       end as data_availability_reason
                from financial_instrument fi
                cross join counts c
                where fi.id = ?
                """, (rs, rowNum) -> new PreferredListingDecision(
                rs.getObject("listing_id", UUID.class),
                rs.getString("data_availability_reason")), instrumentId, instrumentId)
                .stream()
                .findFirst();
    }

    private List<ObservedListingPrice> findObservedPrices(UUID listingId, LocalDate from, LocalDate to) {
        return jdbcTemplate.query("""
                select price_date, open, high, low, close, adjusted_close, volume, status,
                       data_provider_code, retrieved_at
                from observed_price
                where listing_id = ?
                  and price_date >= ?
                  and price_date <= ?
                order by price_date asc
                """, (rs, rowNum) -> new ObservedListingPrice(
                rs.getDate("price_date").toLocalDate(),
                rs.getBigDecimal("open"),
                rs.getBigDecimal("high"),
                rs.getBigDecimal("low"),
                rs.getBigDecimal("close"),
                rs.getBigDecimal("adjusted_close"),
                rs.getBigDecimal("volume"),
                rs.getString("status"),
                rs.getString("data_provider_code"),
                rs.getObject("retrieved_at", java.time.OffsetDateTime.class)), listingId, from, to);
    }

    private LatestListingPrice mapLatestListingPrice(ResultSet rs, boolean finalOnly) throws SQLException {
        boolean hasObservedPrice = rs.getDate("price_date") != null;
        String dataAvailability = hasObservedPrice ? rs.getString("data_availability") : "unavailable";
        String dataAvailabilityReason = rs.getString("data_availability_reason");
        if (!hasObservedPrice && dataAvailabilityReason == null) {
            dataAvailabilityReason = finalOnly ? "no_final_price" : "no_price_history";
        }
        return new LatestListingPrice(
                rs.getObject("listing_id", UUID.class),
                rs.getObject("financial_instrument_id", UUID.class),
                hasObservedPrice ? rs.getDate("price_date").toLocalDate() : null,
                rs.getBigDecimal("open"),
                rs.getBigDecimal("high"),
                rs.getBigDecimal("low"),
                rs.getBigDecimal("close"),
                rs.getBigDecimal("adjusted_close"),
                rs.getBigDecimal("volume"),
                rs.getString("currency_code"),
                rs.getString("price_status"),
                dataAvailability,
                dataAvailabilityReason,
                rs.getString("data_provider_code"),
                rs.getObject("retrieved_at", java.time.OffsetDateTime.class));
    }

    private void assertJdbcTemplateAvailable() {
        if (jdbcTemplate == null) {
            throw new IllegalStateException("Listing price reads require JDBC infrastructure");
        }
    }

    private record ListingPriceHeader(
            UUID listingId,
            UUID instrumentId,
            String currency,
            String dataAvailability,
            String dataAvailabilityReason) {
    }

    private record PreferredListingDecision(
            UUID listingId,
            String dataAvailabilityReason) {
    }
}
