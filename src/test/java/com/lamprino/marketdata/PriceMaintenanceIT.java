package com.lamprino.marketdata;

import static java.math.BigDecimal.ONE;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.ResourceAccessException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lamprino.marketdata.application.ingestion.ListingPriceMaintenance;
import com.lamprino.marketdata.application.ingestion.NormalizedObservedPrice;
import com.lamprino.marketdata.application.ingestion.QualifiedDelayedTradeFeed;
import com.lamprino.marketdata.application.ingestion.QualifiedFinalFeed;
import com.lamprino.marketdata.domain.repository.ListingPriceRepository;
import com.lamprino.marketdata.domain.repository.CurrentPriceRepository;
import com.lamprino.marketdata.domain.repository.UniverseMembershipRepository;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "market-data.ingestion.providers.fixture.spacing=1ms",
        "market-data.ingestion.providers.fixture.attempts=2",
        "market-data.ingestion.providers.fixture.backoff=1ms" })
@ActiveProfiles("test")
class PriceMaintenanceIT {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @Autowired ListingPriceMaintenance jobs;
    @Autowired UniverseMembershipRepository membership;
    @Autowired ListingPriceRepository prices;
    @Autowired CurrentPriceRepository current;
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate jdbc;

    private final UUID listing = UUID.randomUUID();
    private final LocalDate latest = LocalDate.parse("2026-06-01");
    private final LocalDate recent = LocalDate.parse("2026-05-29");
    private final LocalDate oldest = LocalDate.parse("2015-05-29");
    private final List<List<LocalDate>> requests = new ArrayList<>();

    @BeforeEach
    void enroll() {
        jdbc.update("update listing set universe_member=false");
        jdbc.update("""
                insert into venue (venue_code, name, country, timezone, calendar_code, created_at, updated_at)
                values ('XETR','Xetra','DE','Europe/Berlin','XETR',now(),now()) on conflict do nothing
                """);
        var instrument = UUID.randomUUID();
        jdbc.update("""
                insert into financial_instrument (id, instrument_type, name, status, data_availability, created_at, updated_at)
                values (?, 'etf', 'World', 'active', 'available', now(), now())
                """, instrument);
        jdbc.update("""
                insert into listing (id, financial_instrument_id, venue_code, symbol, currency_code, status,
                    data_availability, universe_member, created_at, updated_at)
                values (?, ?, 'XETR', ?, 'EUR', 'active', 'available', true, now(), now())
                """, listing, instrument, listing.toString().substring(0, 8));
    }

    @Test
    void retriesExhaustedWindowFromStoredFinalDatesAndDoesNotTriggerJobsOnReads() {
        var feed = new Fixture();
        jobs.runFinal(feed);
        assertThat(requests).containsExactly(List.of(latest), List.of(recent), List.of(recent), List.of(oldest));
        assertThat(http.getForEntity("/listings/{id}/prices?from={from}&to={to}", String.class, listing, oldest, latest)
                .getBody())
                .contains("fixture", "2026-06-01");
        assertThat(requests).hasSize(4);
        requests.clear();
        feed = new Fixture();
        feed.unavailable = false;
        jobs.runFinal(feed);
        assertThat(requests).containsExactly(List.of(recent));
        assertThat(prices.findHistoricalByListingId(listing, oldest, latest).orElseThrow().items())
                .extracting("date").containsExactly(oldest, recent, latest);
    }

    @Test
    void unenrollmentDuringRefreshStopsNewWindowsUntilReenrolled() {
        jobs.runFinal(new Fixture() {
            @Override
            public List<NormalizedObservedPrice> fetch(UUID id, List<LocalDate> dates) {
                membership.updateListingMembership(id, false);
                return super.fetch(id, dates);
            }
        });
        jobs.runFinal(new Fixture());
        assertThat(requests).containsExactly(List.of(latest));
        assertThat(prices.findHistoricalByListingId(listing, oldest, latest).orElseThrow().items())
                .extracting("date").containsExactly(latest);

        membership.updateListingMembership(listing, true);
        var feed = new Fixture();
        feed.unavailable = false;
        jobs.runFinal(feed);
        assertThat(requests).containsExactly(List.of(latest), List.of(recent), List.of(oldest));
    }

    @Test
    void rollsBackWholeWindowOnWriteFailureAndRetriesItsDatesOnTheNextRun() {
        var feed = new Fixture() {
            @Override
            public Plan plan(UUID id, Instant now) {
                return new Plan(latest, List.of(List.of(oldest, recent)));
            }

            @Override
            public List<NormalizedObservedPrice> fetch(UUID id, List<LocalDate> dates) {
                requests.add(dates);
                return dates.stream()
                        .map(date -> bar(date, unavailable && date.equals(recent) ? new BigDecimal("1e30") : ONE))
                        .toList();
            }
        };
        jobs.runFinal(feed);
        assertThat(prices.findHistoricalByListingId(listing, oldest, latest).orElseThrow().items())
                .extracting("date").containsExactly(latest);

        feed.unavailable = false;
        jobs.runFinal(feed);
        assertThat(requests).containsExactly(List.of(latest), List.of(oldest, recent), List.of(oldest, recent));
        assertThat(prices.findHistoricalByListingId(listing, oldest, latest).orElseThrow().items())
                .extracting("date").containsExactly(oldest, recent, latest);
    }

    @Test
    void prioritizesAFinalThatBecomesDueBetweenHistoricalWindows() {
        var next = latest.plusDays(1);
        var feed = new Fixture() {
            @Override
            public Plan plan(UUID id, Instant now) {
                return new Plan(requests.contains(List.of(recent)) ? next : latest,
                        List.of(List.of(recent), List.of(oldest)));
            }
        };
        feed.unavailable = false;
        jobs.runFinal(feed);
        assertThat(requests).containsExactly(List.of(latest), List.of(recent), List.of(next), List.of(oldest));
    }

    @Test
    void recordsQualifiedFactOutcomesIndependentlyAndClearsAFailureOnSuccess() {
        jobs.runFinal(new Fixture() {
            @Override
            public List<NormalizedObservedPrice> fetch(UUID id, List<LocalDate> dates) {
                throw new ResourceAccessException("provider offline");
            }
        });
        assertThat(current.findMaintenanceState(listing, "final_close")).contains("provider_unavailable");
        assertThat(current.findMaintenanceState(listing, "delayed_trade")).isEmpty();

        jobs.runDelayed(new QualifiedDelayedTradeFeed() {
            public String providerCode() { return "fixture"; }
            public String cron() { return "0 */20 * * * *"; }
            public boolean supports(UUID id) { return id.equals(listing); }
            public void refresh(UUID id, Instant now) { }
        });
        assertThat(current.findMaintenanceState(listing, "delayed_trade")).contains("maintained");
        assertThat(current.findMaintenanceState(listing, "final_close")).contains("provider_unavailable");

        var available = new Fixture();
        available.unavailable = false;
        jobs.runFinal(available);
        assertThat(current.findMaintenanceState(listing, "final_close")).contains("maintained");
    }

    @Test
    void delayedTradeCanRefreshIndependentlyAndStopsRetriesAfterUnenrollment() {
        var attempts = new ArrayList<UUID>();
        QualifiedDelayedTradeFeed feed = new QualifiedDelayedTradeFeed() {
            public String providerCode() { return "fixture"; }
            public String cron() { return "0 */20 * * * *"; }
            public boolean supports(UUID id) { return id.equals(listing); }

            public void refresh(UUID id, Instant now) {
                attempts.add(id);
                membership.updateListingMembership(id, false);
                throw new ResourceAccessException("timeout");
            }
        };
        jobs.runDelayed(feed);
        jobs.runDelayed(feed);
        assertThat(attempts).containsExactly(listing);
        assertThat(prices.findHistoricalByListingId(listing, oldest, latest).orElseThrow().items()).isEmpty();
    }

    class Fixture implements QualifiedFinalFeed {
        boolean unavailable = true;
        public String providerCode() { return "fixture"; }
        public String cron() { return "0 0 20 * * *"; }
        public Plan plan(UUID id, Instant now) {
            return new Plan(latest, List.of(List.of(recent), List.of(oldest)));
        }
        public List<NormalizedObservedPrice> fetch(UUID id, List<LocalDate> dates) {
            requests.add(dates);
            if (unavailable && dates.contains(recent)) {
                throw new ResourceAccessException("timeout");
            }
            return dates.stream().map(date -> bar(date, ONE)).toList();
        }

        NormalizedObservedPrice bar(LocalDate date, BigDecimal close) {
            return new NormalizedObservedPrice(date, ONE, ONE, ONE, close, null,
                    ONE, "final", providerCode(), OffsetDateTime.parse("2026-06-02T00:00Z"));
        }
    }
}
