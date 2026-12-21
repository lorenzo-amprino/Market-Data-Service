package com.lamprino.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.ResourceAccessException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lamprino.marketdata.application.ingestion.FirdsCensusJob;
import com.lamprino.marketdata.application.ingestion.ProviderCalls;
import com.lamprino.marketdata.domain.firds.FirdsCensus;
import com.lamprino.marketdata.domain.firds.FirdsFull;
import com.lamprino.marketdata.domain.firds.FirdsReport;
import com.lamprino.marketdata.domain.firds.FirdsSource;

@Testcontainers
@SpringBootTest(properties = "market-data.ingestion.providers.esma.backoff=1ms")
@ActiveProfiles("test")
class FirdsCensusIT {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @Autowired
    FirdsCensus census;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ProviderCalls calls;

    @Test
    void onlyCompleteReleasesBecomeVisibleAndAbsenceDoesNotRetireInstruments() {
        jdbc.update("""
                insert into financial_instrument (id, instrument_type, isin, name, status, data_availability,
                    created_at, updated_at) values (gen_random_uuid(), 'etf', 'IE00BK5BQT80', 'World',
                    'active', 'available', now(), now())
                """);
        var first = new FirdsFull(LocalDate.parse("2026-12-12"), List.of("first.zip"));
        var second = new FirdsFull(LocalDate.parse("2026-12-19"), List.of("second.zip"));
        var report = new FirdsReport("HK0405033157", "Yuexiu", "CBCIXS", "FRAV", "FRAB");
        var conflict = new FirdsReport("HK0405033157", "Yuexiu REIT", "CBCIXU", "FRAB", "FRAB");
        var clock = Clock.fixed(Instant.parse("2026-12-20T01:00:00Z"), ZoneOffset.UTC);
        var source = new FirdsSource() {
            FirdsFull current = first;
            boolean interrupted;
            boolean timeout = true;

            public FirdsFull latest() {
                return current;
            }

            public void read(FirdsFull full, Consumer<FirdsReport> sink) {
                sink.accept(report);
                if (timeout) {
                    timeout = false;
                    throw new ResourceAccessException("archive timeout");
                }
                if (interrupted) {
                    for (int i = 0; i < 1100; i++) {
                        sink.accept(report);
                    }
                    throw new IllegalStateException("interrupted");
                }
                if (full.equals(first)) {
                    sink.accept(conflict);
                }
            }
        };
        var job = new FirdsCensusJob(source, census, clock, calls);
        assertThat(census.latest()).isEmpty();
        job.run();
        job.run();
        source.current = second;
        source.interrupted = true;
        assertThatThrownBy(job::run).hasMessage("interrupted");
        var published = census.latest().orElseThrow();
        assertThat(published.full()).isEqualTo(first);
        assertThat(published.retrievedAt()).isEqualTo(clock.instant());
        var reports = new ArrayList<FirdsReport>();
        census.read(published.full().release(), reports::add);
        assertThat(reports).containsExactlyInAnyOrder(report, conflict);
        census.read(second.release(), row -> { throw new AssertionError("partial release"); });

        source.interrupted = false;
        job.run();
        assertThat(census.latest().orElseThrow().full()).isEqualTo(second);
        assertThat(jdbc.queryForList("select status from financial_instrument", String.class)).containsExactly("active");
    }
}
