package com.lamprino.marketdata.persistence.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.lamprino.marketdata.domain.model.CurrentListingPrice.Listing;
import com.lamprino.marketdata.domain.model.CurrentListingPrice.Value;
import com.lamprino.marketdata.domain.repository.CurrentPriceRepository;

@Repository
class JdbcCurrentPriceRepository implements CurrentPriceRepository {
    private final ObjectProvider<JdbcTemplate> jdbc;

    JdbcCurrentPriceRepository(ObjectProvider<JdbcTemplate> jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Listing> findListing(UUID listingId) {
        return jdbc.getObject().query("""
                select financial_instrument_id, id, venue_code, symbol, currency_code
                from listing where id = ?
                """, JdbcCurrentPriceRepository::mapListing, listingId).stream().findFirst();
    }

    @Override
    public List<Listing> findListings(UUID instrumentId) {
        return jdbc.getObject().query("""
                select financial_instrument_id, id, venue_code, symbol, currency_code
                from listing where financial_instrument_id = ?
                order by venue_code, symbol, id
                """, JdbcCurrentPriceRepository::mapListing, instrumentId);
    }

    private static Listing mapListing(ResultSet rs, int row) throws SQLException {
        return new Listing(rs.getObject("financial_instrument_id", UUID.class),
                rs.getObject("id", UUID.class), rs.getString("venue_code"),
                rs.getString("symbol"), rs.getString("currency_code"));
    }

    @Override
    public Optional<Value> findDelayedTrade(UUID listingId, LocalDate sessionDate, Instant now) {
        return jdbc.getObject().query("""
                select price, session_date, data_provider_code, retrieved_at, executed_at
                from delayed_trade
                where listing_id = ? and session_date = ? and not cancelled
                  and retrieved_at <= ?
                order by executed_at desc, trade_id
                limit 1
                """, (rs, row) -> new Value(rs.getBigDecimal("price"), rs.getObject("session_date", LocalDate.class),
                rs.getString("data_provider_code"), rs.getObject("retrieved_at", OffsetDateTime.class),
                rs.getObject("executed_at", OffsetDateTime.class)),
                listingId, sessionDate, now.atOffset(ZoneOffset.UTC)).stream().findFirst();
    }

    @Override
    public boolean hasDelayedTrades(UUID listingId) {
        return Boolean.TRUE.equals(jdbc.getObject().queryForObject("""
                select exists(select 1 from delayed_trade where listing_id = ?)
                """, Boolean.class, listingId));
    }

    @Override
    public Optional<Value> findFinalClose(UUID listingId, LocalDate lastCompleted, LocalDate expectedFinal) {
        return jdbc.getObject().query("""
                select p.close, p.price_date, p.data_provider_code, p.retrieved_at
                from observed_price p
                join listing l on l.id = p.listing_id
                join venue v using (venue_code)
                left join market_calendar_day d on d.calendar_code = v.calendar_code and d.session_date = p.price_date
                where p.listing_id = ? and p.status = 'final' and p.price_date <= ?
                  and (p.price_date < ? or d.closes_at is not null)
                order by p.price_date desc
                limit 1
                """, (rs, row) -> new Value(rs.getBigDecimal("close"), rs.getObject("price_date", LocalDate.class),
                rs.getString("data_provider_code"), rs.getObject("retrieved_at", OffsetDateTime.class), null),
                listingId, lastCompleted, expectedFinal).stream().findFirst();
    }

    @Override
    public Optional<String> findMaintenanceState(UUID listingId, String fact) {
        return jdbc.getObject().query("""
                select state from current_price_maintenance where listing_id = ? and fact = ?
                """, (rs, row) -> rs.getString("state"), listingId, fact).stream().findFirst();
    }

    @Override
    public void recordMaintenance(UUID listingId, String fact, boolean succeeded) {
        jdbc.getObject().update("""
                insert into current_price_maintenance (listing_id, fact, state)
                select id, ?, ? from listing where id = ? and universe_member for update
                on conflict (listing_id, fact) do update set state = excluded.state
                """, fact, succeeded ? "maintained" : "provider_unavailable", listingId);
    }
}
