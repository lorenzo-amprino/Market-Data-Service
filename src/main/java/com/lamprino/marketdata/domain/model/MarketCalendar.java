package com.lamprino.marketdata.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Session dates are Venue-local. Each unknown expectation is null independently. */
public record MarketCalendar(LocalDate lastStarted, LocalDate lastCompleted, LocalDate expectedFinal) {
    public record Day(LocalDate date, Instant opensAt, Instant closesAt, Instant finalExpectedAt) {}

    /** Ascending calendar days. Never infer a closure from a missing day. */
    public static MarketCalendar evaluate(List<Day> days, LocalDate today, Instant now) {
        LocalDate started = null;
        LocalDate completed = null;
        LocalDate cursor = today;
        for (Day day : days.reversed()) {
            if (day.date().isAfter(today)) {
                continue;
            }
            if (!day.date().equals(cursor)) {
                break;
            }
            cursor = cursor.minusDays(1);
            if (day.opensAt() == null || day.opensAt().isAfter(now)) {
                continue;
            }
            if (started == null) {
                started = day.date();
            }
            if (!day.closesAt().isAfter(now)) {
                if (completed == null) {
                    completed = day.date();
                }
                if (day.finalExpectedAt() == null) {
                    break;
                }
                if (!day.finalExpectedAt().isAfter(now)) {
                    return new MarketCalendar(started, completed, day.date());
                }
            }
        }
        return new MarketCalendar(started, completed, null);
    }
}
