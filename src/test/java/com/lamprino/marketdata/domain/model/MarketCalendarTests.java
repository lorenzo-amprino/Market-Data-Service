package com.lamprino.marketdata.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

class MarketCalendarTests {
    private static final LocalDate FRIDAY = LocalDate.parse("2026-04-03");
    private static final LocalDate TUESDAY = FRIDAY.plusDays(4);
    private static final Instant OPEN = Instant.parse("2026-04-07T07:00:00Z");
    private static final Instant CLOSE = Instant.parse("2026-04-07T11:00:00Z");
    private static final Instant DUE = Instant.parse("2026-04-07T11:35:00Z");
    private final List<MarketCalendar.Day> days = List.of(
            new MarketCalendar.Day(FRIDAY, Instant.parse("2026-04-03T07:00:00Z"),
                    Instant.parse("2026-04-03T15:30:00Z"), Instant.parse("2026-04-03T16:00:00Z")),
            new MarketCalendar.Day(FRIDAY.plusDays(1), null, null, null),
            new MarketCalendar.Day(FRIDAY.plusDays(2), null, null, null),
            new MarketCalendar.Day(FRIDAY.plusDays(3), null, null, null),
            new MarketCalendar.Day(TUESDAY, OPEN, CLOSE, DUE));

    @Test
    void rollsTradesAtOpenAndFinalsOnlyAtThePublicationDeadlineAfterAnEarlyClose() {
        assertThat(at(OPEN.minusNanos(1)).lastStarted()).isEqualTo(FRIDAY);
        assertThat(at(OPEN).lastStarted()).isEqualTo(TUESDAY);
        assertThat(at(CLOSE.minusNanos(1)).lastCompleted()).isEqualTo(FRIDAY);
        assertThat(at(CLOSE).lastCompleted()).isEqualTo(TUESDAY);
        assertThat(at(DUE.minusNanos(1)).expectedFinal()).isEqualTo(FRIDAY);
        assertThat(at(DUE).expectedFinal()).isEqualTo(TUESDAY);
    }

    @Test
    void missingPublicationDeadlineDoesNotInvalidateTheTradeSession() {
        var noDeadline = new MarketCalendar.Day(TUESDAY, OPEN, CLOSE, null);
        var calendar = MarketCalendar.evaluate(List.of(noDeadline), TUESDAY, DUE);
        assertThat(calendar.lastStarted()).isEqualTo(TUESDAY);
        assertThat(calendar.lastCompleted()).isEqualTo(TUESDAY);
        assertThat(calendar.expectedFinal()).isNull();
    }

    @Test
    void explicitClosuresCarryFridayThroughTheWeekendAndHolidayButGapsDoNot() {
        for (int i = 1; i <= 3; i++) {
            var calendar = MarketCalendar.evaluate(days, FRIDAY.plusDays(i), OPEN.minusNanos(1));
            assertThat(calendar.lastStarted()).isEqualTo(FRIDAY);
            assertThat(calendar.expectedFinal()).isEqualTo(FRIDAY);
        }
        var incomplete = MarketCalendar.evaluate(days.subList(0, 3), TUESDAY, OPEN);
        assertThat(incomplete.lastStarted()).isNull();
        assertThat(incomplete.expectedFinal()).isNull();
        var missingHoliday = MarketCalendar.evaluate(List.of(days.getFirst(), days.getLast()), TUESDAY, OPEN);
        assertThat(missingHoliday.lastStarted()).isEqualTo(TUESDAY);
        assertThat(missingHoliday.expectedFinal()).isNull();
    }

    private MarketCalendar at(Instant now) {
        return MarketCalendar.evaluate(days, TUESDAY, now);
    }
}
