package com.lamprino.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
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
import com.lamprino.marketdata.application.ingestion.FirdsListingReconciliationJob;
import com.lamprino.marketdata.application.ingestion.ProviderCalls;
import com.lamprino.marketdata.domain.firds.FirdsCensus;
import com.lamprino.marketdata.domain.firds.FirdsFull;
import com.lamprino.marketdata.domain.firds.FirdsReport;
import com.lamprino.marketdata.domain.firds.FirdsSource;
import com.lamprino.marketdata.domain.repository.FinancialInstrumentCatalogRepository;
import com.lamprino.marketdata.domain.repository.UniverseMembershipRepository;

@Testcontainers
@SpringBootTest(properties = "market-data.ingestion.providers.esma.backoff=1ms")
@ActiveProfiles("test")
class FirdsCensusIT {
    @Autowired
    FirdsListingReconciliationJob listings;

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @Autowired
    FirdsCensus census;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ProviderCalls calls;
    @Autowired
    FinancialInstrumentCatalogRepository catalog;
    @Autowired
    UniverseMembershipRepository membership;

    @BeforeEach
    void clearCensus() {
        jdbc.execute("truncate firds_full, firds_full_import, financial_instrument, venue cascade");
    }

    @Test
    void retriesOnlyTheUnfinishedArchiveAndPublishesTheCompleteMultipartRelease() {
        var old = new FirdsFull(LocalDate.parse("2026-11-28"), List.of("old.zip"));
        var next = new FirdsFull(old.release().plusWeeks(1), List.of("part-one.zip", "part-two.zip"));
        var now = Instant.parse("2026-12-06T00:00:00Z");
        var firstReport = new FirdsReport("IE0000830129", "Barings", "CMXXXS", "XOFF", null);
        var secondReport = new FirdsReport("LU0290358497", "XEON", "CEOGES", "ETFP", null);
        var alternateName = new FirdsReport(secondReport.isin(), "Xtrackers Overnight Rate Swap", "CEOGES", "XETA", null);
        census.publish(new FirdsCensus.Snapshot(old, now), sink -> sink.accept(firstReport));
        var requests = new ArrayList<String>();
        var source = new FirdsSource() {
            boolean interrupted = true;

            public FirdsFull latest() {
                return next;
            }

            public void read(FirdsFull full, Consumer<FirdsReport> sink) {
                String part = full.sources().getFirst();
                requests.add(part);
                sink.accept(part.equals("part-one.zip") ? firstReport : secondReport);
                if (part.equals("part-two.zip") && interrupted) {
                    throw new IllegalStateException("archive interrupted");
                }
                if (part.equals("part-two.zip")) {
                    sink.accept(alternateName);
                }
            }
        };
        var clock = Clock.fixed(now, ZoneOffset.UTC);

        assertThatThrownBy(new FirdsCensusJob(source, census, clock, calls, listings)::run)
                .hasMessage("archive interrupted");
        assertThat(census.latest().orElseThrow().full()).isEqualTo(old);
        assertThat(catalog.findByIsin(secondReport.isin())).isEmpty();
        census.read(next.release(), report -> { throw new AssertionError("partial release"); });

        source.interrupted = false;
        var resumedJob = new FirdsCensusJob(source, census, clock, calls, listings);
        resumedJob.run();
        resumedJob.run();
        assertThat(requests).containsExactly("part-one.zip", "part-two.zip", "part-two.zip");
        var reports = new ArrayList<FirdsReport>();
        census.read(next.release(), reports::add);
        assertThat(reports).containsExactlyInAnyOrder(firstReport, secondReport, alternateName);
        var admitted = catalog.findByIsin(secondReport.isin()).orElseThrow().instrument();
        assertThat(admitted.name()).isEqualTo("XEON");
        assertThat(admitted.cfiGroup()).isEqualTo("CE");
    }

    @Test
    void onlyCompleteReleasesBecomeVisibleAndOnlyCoherentEvidenceChangesTheCatalog() {
        var existingId = UUID.randomUUID();
        var listingId = UUID.randomUUID();
        String existingIsin = "IE00BK5BQT80";
        String newIsin = "HK0405033157";
        jdbc.update("""
                insert into financial_instrument (id, instrument_type, isin, name, status, data_availability,
                    created_at, updated_at) values (?, 'etf', ?, 'World',
                    'active', 'available', now(), now())
                """, existingId, existingIsin);
        jdbc.update("""
                insert into etf_metadata (financial_instrument_id, fund_manager, created_at, updated_at)
                values (?, 'Vanguard', now(), now())
                """, existingId);
        jdbc.update("""
                insert into venue (venue_code, name, timezone, calendar_code, created_at, updated_at)
                values ('XETR', 'Xetra', 'Europe/Berlin', 'XETR', now(), now())
                """);
        jdbc.update("""
                insert into listing (id, financial_instrument_id, venue_code, symbol, currency_code,
                    status, data_availability, created_at, updated_at)
                values (?, ?, 'XETR', 'VWCE', 'EUR', 'active', 'available', now(), now())
                """, listingId, existingId);
        membership.updateFinancialInstrumentMembership(existingId, true);
        var first = new FirdsFull(LocalDate.parse("2026-12-12"), List.of("first.zip"));
        var second = new FirdsFull(LocalDate.parse("2026-12-19"), List.of("second.zip"));
        var third = new FirdsFull(LocalDate.parse("2026-12-26"), List.of("third.zip"));
        var fourth = new FirdsFull(LocalDate.parse("2027-01-02"), List.of("fourth.zip"));
        var reit = new FirdsReport(newIsin, "Yuexiu", "CBCIXS", "FRAV", "FRAB");
        var reitConflict = new FirdsReport(newIsin, "Yuexiu", "CBCIXU", "FRAB", "FRAB");
        var etf = new FirdsReport(existingIsin, "Vanguard", "CEOGES", "XETR", "XETR");
        var reclassified = new FirdsReport(existingIsin, "Vanguard", "CIOIES", "XMIL", "XETR");
        var clock = Clock.fixed(Instant.parse("2026-12-20T01:00:00Z"), ZoneOffset.UTC);
        var source = new FirdsSource() {
            FirdsFull current = first;
            boolean interrupted;
            boolean timeout = true;

            public FirdsFull latest() {
                return current;
            }

            public void read(FirdsFull full, Consumer<FirdsReport> sink) {
                if (timeout) {
                    sink.accept(reit);
                    timeout = false;
                    throw new ResourceAccessException("archive timeout");
                }
                if (interrupted) {
                    for (int i = 0; i < 1100; i++) {
                        sink.accept(reit);
                    }
                    throw new IllegalStateException("interrupted");
                }
                if (full.equals(first)) {
                    sink.accept(etf);
                    sink.accept(reit);
                    sink.accept(reitConflict);
                } else if (full.equals(second)) {
                    sink.accept(etf);
                    sink.accept(reclassified);
                    sink.accept(new FirdsReport("LU0052221412", "Unknown", "CXOMMS", "XETR", null));
                    sink.accept(new FirdsReport("US0378331005", "Malformed CFI", "CE", "XETR", null));
                    sink.accept(new FirdsReport("US5949181045", "  ", "CSOMMS", "XETR", null));
                } else if (full.equals(third)) {
                    sink.accept(reclassified);
                    sink.accept(reit);
                    sink.accept(new FirdsReport(newIsin, "Yuexiu", "CBCIXS", "FRAB", "FRAB"));
                } else {
                    sink.accept(etf);
                }
            }
        };
        var job = new FirdsCensusJob(source, census, clock, calls, listings);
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
        assertThat(reports).containsExactlyInAnyOrder(etf, reit, reitConflict);
        census.read(second.release(), row -> { throw new AssertionError("partial release"); });
        assertThat(catalog.findByIsin(newIsin)).isEmpty();
        assertThat(catalog.findById(existingId).orElseThrow().cfiGroup()).isEqualTo("CE");

        source.interrupted = false;
        job.run();
        assertThat(census.latest().orElseThrow().full()).isEqualTo(second);
        for (String isin : List.of(newIsin, "LU0052221412", "US0378331005")) {
            assertThat(catalog.findByIsin(isin)).isEmpty();
        }
        var stillEtf = catalog.findById(existingId).orElseThrow();
        assertThat(stillEtf.instrumentType()).isEqualTo("etf");
        assertThat(stillEtf.cfiGroup()).isEqualTo("CE");
        assertThat(stillEtf.metadata()).containsEntry("fund_manager", "Vanguard");

        source.current = third;
        job.run();
        var updated = catalog.findById(existingId).orElseThrow();
        assertThat(updated.name()).isEqualTo("World");
        assertThat(updated.instrumentType()).isEqualTo("collective_investment_vehicle");
        assertThat(updated.cfiGroup()).isEqualTo("CI");
        assertThat(updated.metadata()).isEmpty();
        assertThat(catalog.findListingsByInstrumentId(existingId)).extracting(listing -> listing.listingId())
                .containsExactly(listingId);
        assertThat(membership.findFinancialInstrumentMembership(existingId).orElseThrow().universeMember()).isTrue();
        var admitted = catalog.findByIsin(newIsin).orElseThrow().instrument();
        assertThat(admitted.name()).isEqualTo("Yuexiu");
        assertThat(admitted.instrumentType()).isEqualTo("collective_investment_vehicle");
        assertThat(admitted.cfiGroup()).isEqualTo("CB");
        assertThat(catalog.findListingsByInstrumentId(admitted.instrumentId())).isEmpty();
        assertThat(membership.findFinancialInstrumentMembership(admitted.instrumentId()).orElseThrow().universeMember())
                .isTrue();
        assertThat(catalog.findByIsin("US5949181045").orElseThrow().instrument().name())
                .isEqualTo("US5949181045");

        membership.updateFinancialInstrumentMembership(existingId, false);
        source.current = fourth;
        job.run();
        assertThat(catalog.findById(existingId).orElseThrow().cfiGroup()).isEqualTo("CI");
        assertThat(membership.findFinancialInstrumentMembership(existingId).orElseThrow().universeMember()).isFalse();
        membership.updateFinancialInstrumentMembership(existingId, true);
        source.current = new FirdsFull(fourth.release().plusWeeks(1), List.of("fifth.zip"));
        job.run();
        var restoredEtf = catalog.findById(existingId).orElseThrow();
        assertThat(restoredEtf.instrumentType()).isEqualTo("etf");
        assertThat(restoredEtf.cfiGroup()).isEqualTo("CE");
        assertThat(restoredEtf.metadata()).containsEntry("fund_manager", "Vanguard");
        var absentFromFull = catalog.findById(admitted.instrumentId()).orElseThrow();
        assertThat(absentFromFull.cfiGroup()).isEqualTo("CB");
        assertThat(absentFromFull.status()).isEqualTo("active");
    }
}
