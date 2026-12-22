package com.lamprino.marketdata.persistence.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
import com.lamprino.marketdata.domain.model.MarketCalendar;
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
    public Optional<LatestListingPrice> findLatestByListingId(
            UUID listingId, boolean finalOnly, MarketCalendar calendar, Instant now) {
        assertJdbcTemplateAvailable();
        var instant = now.atOffset(ZoneOffset.UTC);
        boolean unknownCalendar = (finalOnly ? calendar.lastCompleted() : calendar.lastStarted()) == null;
        return jdbcTemplate.query("""
                select l.id as listing_id, l.financial_instrument_id, l.currency_code,
                       l.data_availability,
                       case when ? and exists (
                             select from observed_price where listing_id = l.id and (not ? or status = 'final')
                           ) then 'market_calendar_unavailable' else l.data_availability_reason
                       end as data_availability_reason,
                       op.price_date, op.open, op.high, op.low, op.close, op.adjusted_close,
                       op.volume, op.status as price_status, op.data_provider_code, op.retrieved_at
                from listing l
                join venue v using (venue_code)
                left join lateral (
                  select p.price_date, p.open, p.high, p.low, p.close, p.adjusted_close, p.volume, p.status,
                         p.data_provider_code, p.retrieved_at
                  from observed_price p
                  join market_calendar_day d on d.calendar_code = v.calendar_code and d.session_date = p.price_date
                  where p.listing_id = l.id
                    and ((p.status = 'final' and p.price_date <= ? and d.closes_at <= ?)
                      or (not ? and p.status = 'provisional' and p.price_date <= ? and d.opens_at <= ?))
                  order by p.price_date desc
                  limit 1
                ) op on true
                where l.id = ?
                """, (rs, rowNum) -> mapLatestListingPrice(rs, finalOnly), unknownCalendar, finalOnly,
                calendar.lastCompleted(), instant, finalOnly, calendar.lastStarted(), instant, listingId)
                .stream()
                .findFirst();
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
}
