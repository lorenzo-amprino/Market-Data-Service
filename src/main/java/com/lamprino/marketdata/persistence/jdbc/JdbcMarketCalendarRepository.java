package com.lamprino.marketdata.persistence.jdbc;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.lamprino.marketdata.domain.model.MarketCalendar;
import com.lamprino.marketdata.domain.repository.MarketCalendarRepository;

@Repository
class JdbcMarketCalendarRepository implements MarketCalendarRepository {
    private final ObjectProvider<JdbcTemplate> jdbc;

    JdbcMarketCalendarRepository(ObjectProvider<JdbcTemplate> jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public MarketCalendar forListing(UUID listingId, Instant now) {
        var schedules = jdbc.getObject().query("""
                select v.calendar_code, v.timezone
                from listing l join venue v using (venue_code)
                where l.id = ? and btrim(v.calendar_code) <> ''
                """, (rs, row) -> new Schedule(rs.getString("calendar_code"), rs.getString("timezone")), listingId);
        if (schedules.isEmpty()) {
            return new MarketCalendar(null, null, null);
        }
        Schedule schedule = schedules.getFirst();
        LocalDate today;
        try {
            today = now.atZone(ZoneId.of(schedule.timezone())).toLocalDate();
        } catch (DateTimeException invalidTimezone) {
            return new MarketCalendar(null, null, null);
        }
        return evaluate(schedule.code(), today, now);
    }

    private MarketCalendar evaluate(String code, LocalDate today, Instant now) {
        var days = jdbc.getObject().query("""
                select session_date, opens_at, closes_at, final_expected_at
                from market_calendar_day
                where calendar_code = ? and session_date <= ?
                  and session_date >= coalesce((
                    select max(session_date) from market_calendar_day
                    where calendar_code = ? and session_date <= ? and final_expected_at <= ?
                  ), '-infinity'::date)
                order by session_date
                """, (rs, row) -> new MarketCalendar.Day(rs.getObject("session_date", LocalDate.class),
                instant(rs.getObject("opens_at", OffsetDateTime.class)),
                instant(rs.getObject("closes_at", OffsetDateTime.class)),
                instant(rs.getObject("final_expected_at", OffsetDateTime.class))),
                code, today, code, today, now.atOffset(ZoneOffset.UTC));
        return MarketCalendar.evaluate(days, today, now);
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private record Schedule(String code, String timezone) {}
}
