package com.lamprino.marketdata;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lamprino.marketdata.application.ingestion.FirdsCensusJob;
import com.lamprino.marketdata.application.ingestion.FirdsListingReconciliationJob;
import com.lamprino.marketdata.application.ingestion.ProviderCalls;
import com.lamprino.marketdata.application.ingestion.QualifiedFirdsListingSource;
import com.lamprino.marketdata.domain.firds.FirdsCensus;
import com.lamprino.marketdata.domain.firds.FirdsFull;
import com.lamprino.marketdata.domain.firds.FirdsListingEvidence;
import com.lamprino.marketdata.domain.firds.FirdsListingReconciliation;
import com.lamprino.marketdata.domain.firds.FirdsReport;
import com.lamprino.marketdata.domain.firds.FirdsSource;
import com.lamprino.marketdata.domain.repository.FinancialInstrumentCatalogRepository;
import com.lamprino.marketdata.domain.repository.ListingPriceRepository;

@Testcontainers
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class FirdsListingReconciliationIT {
    private static final String ISIN = "IE00BK5BQT80";
    private static final LocalDate RELEASE = LocalDate.parse("2026-12-12");
    private static final Instant RETRIEVED = Instant.parse("2026-12-13T06:00:00Z");
    private static final FirdsListingEvidence.Venue ETFP =
            new FirdsListingEvidence.Venue("ETFP", "ETFplus", "Europe/Rome", "ETFPLUS");
    private static final FirdsListingEvidence.Venue XMIL =
            new FirdsListingEvidence.Venue("XMIL", "Borsa Italiana", "Europe/Rome", "XMIL");

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @Autowired
    FirdsCensus census;
    @Autowired
    FirdsListingReconciliation reconciliation;
    @Autowired
    FinancialInstrumentCatalogRepository catalog;
    @Autowired
    ListingPriceRepository prices;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ProviderCalls calls;

    @BeforeEach
    void publishFull() {
        census.publish(new FirdsCensus.Snapshot(new FirdsFull(RELEASE, List.of("full.zip")), RETRIEVED), sink -> {
            sink.accept(new FirdsReport(ISIN, "World", "CEOGES", "ETFP", "XOFF"));
            sink.accept(new FirdsReport(ISIN, "World", "CEOGES", "XMIL", "ETFP"));
            sink.accept(new FirdsReport(ISIN, "World", "CEOGES", "ETFA", null));
        });
    }

    @Test
    void admitsDistinctAttestedLinesAndKeepsTheTradingSegmentAndDocumentedAlias() {
        var first = line("A", "ETFP", ETFP, "WORLD", "EUR", null);
        var second = line("B", "ETFP", ETFP, "WORLD-USD", "USD", null);
        var third = line("C", "XMIL", XMIL, "WORLD", "EUR", null);
        var alias = line("A", "ETFA", ETFP, "WORLD", "EUR", "official-venue-alias-document");
        var aliasOnly = line("F", "ETFA", ETFP, "WORLD-GBP", "GBP", "official-venue-alias-document");
        var technicalOnly = line("D", "XOFF", ETFP, "TECH", "EUR", "mapping-but-not-trading");
        var unverifiedAlias = line("E", "XMIL", ETFP, "NOALIAS", "EUR", null);

        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "WORLD")).isEmpty();
        reconciliation.reconcile(RELEASE, RETRIEVED,
                List.of(first, second, third, alias, aliasOnly, technicalOnly, unverifiedAlias), List.of(), List.of());

        var instrument = catalog.findByIsin(ISIN).orElseThrow().instrument().instrumentId();
        assertThat(catalog.findListingsByInstrumentId(instrument))
                .extracting(listing -> listing.venue().venueCode() + ":" + listing.symbol() + ":" + listing.primary())
                .containsExactly("ETFP:WORLD:false", "ETFP:WORLD-GBP:false", "ETFP:WORLD-USD:false",
                        "XMIL:WORLD:false");
    }

    @Test
    void preservesIdentityOnARenameOrCorrectionButNeverReusesAListingForACurrencyChange() {
        var original = line("A", "ETFP", ETFP, "WORLD", "EUR", null);
        reconciliation.reconcile(RELEASE, RETRIEVED, List.of(original), List.of(), List.of());
        var id = catalog.findByVenueCodeAndSymbol("ETFP", "WORLD").orElseThrow().listing().listingId();
        jdbc.update("""
                insert into data_provider(provider_code, name, created_at, updated_at)
                values ('fixture', 'Test prices', now(), now())
                """);
        jdbc.update("""
                insert into observed_price(listing_id, price_date, close, status, data_provider_code,
                    retrieved_at, created_at, updated_at)
                values (?, ?, 120, 'final', 'fixture', now(), now(), now())
                """, id, RELEASE);
        var oldHistory = prices.findHistoricalByListingId(id, RELEASE, RELEASE).orElseThrow().items();
        assertThat(oldHistory).hasSize(1);

        var rename = change("A", "WORLD-NEW", "EUR", FirdsListingEvidence.LineChange.RENAME, 1);
        var collision = change("B", "WORLD-NEW", "USD", FirdsListingEvidence.LineChange.SNAPSHOT, 1);
        var ambiguous1 = line("C", "ETFP", ETFP, "OTHER", "EUR", null);
        var ambiguous2 = line("C", "ETFP", ETFP, "OTHER", "USD", null);
        var missingStatus = new FirdsListingEvidence.Line(ISIN, "ETFP", ETFP, "D", "UNKNOWN", "EUR", null,
                null, FirdsListingEvidence.LineChange.SNAPSHOT, proof("missing-status"));
        reconciliation.reconcile(RELEASE, RETRIEVED, List.of(rename, collision, ambiguous1, ambiguous2, missingStatus),
                List.of(), List.of());
        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "WORLD-NEW")).isEmpty();
        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "OTHER")).isEmpty();
        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "UNKNOWN")).isEmpty();
        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "WORLD").orElseThrow().listing().listingId()).isEqualTo(id);

        var safeRename = change("A", "WORLD-R", "EUR", FirdsListingEvidence.LineChange.RENAME, 2);
        reconciliation.reconcile(RELEASE, RETRIEVED.plusSeconds(86400), List.of(safeRename), List.of(), List.of());
        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "WORLD")).isEmpty();
        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "WORLD-R").orElseThrow().listing().listingId()).isEqualTo(id);
        assertThat(prices.findHistoricalByListingId(id, RELEASE, RELEASE).orElseThrow().items()).isEqualTo(oldHistory);

        var sameLineCorrection = change("A", "WORLD-R", "USD", FirdsListingEvidence.LineChange.CORRECTION, 3);
        var newLine = change("F", "WORLD-EUR", "EUR", FirdsListingEvidence.LineChange.SNAPSHOT, 3);
        var improperCurrencyChange = change("A", "WORLD-GBP", "GBP", FirdsListingEvidence.LineChange.RENAME, 4);
        var occupiedLookup = change("E", "WORLD-R", "GBP", FirdsListingEvidence.LineChange.SNAPSHOT, 4);
        reconciliation.reconcile(RELEASE, RETRIEVED.plusSeconds(2 * 86400),
                List.of(sameLineCorrection, newLine), List.of(), List.of());
        var corrected = catalog.findByVenueCodeAndSymbol("ETFP", "WORLD-R").orElseThrow().listing();
        assertThat(corrected.listingId()).isEqualTo(id);
        assertThat(corrected.currency()).isEqualTo("USD");
        var distinctId = catalog.findByVenueCodeAndSymbol("ETFP", "WORLD-EUR").orElseThrow().listing().listingId();
        assertThat(distinctId).isNotEqualTo(id);
        assertThat(prices.findHistoricalByListingId(distinctId, RELEASE, RELEASE).orElseThrow().items()).isEmpty();
        reconciliation.reconcile(RELEASE, RETRIEVED.plusSeconds(3 * 86400),
                List.of(improperCurrencyChange, occupiedLookup), List.of(), List.of());
        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "WORLD-GBP")).isEmpty();
        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "WORLD-R").orElseThrow().listing()).isEqualTo(corrected);
    }

    @Test
    void rejectsWhitespaceAroundCanonicallyAttestedVenueAndSymbolOnAdmissionAndCorrection() {
        var original = line("A", "ETFP", ETFP, "WORLD", "EUR", null);
        var dirtySymbol = line("B", "ETFP", ETFP, "WORLD\u00A0", "EUR", null);
        var dirtyVenue = new FirdsListingEvidence.Venue(" ETFP", "ETFplus", "Europe/Rome", "ETFPLUS");
        var dirtyAlias = line("C", "ETFP", dirtyVenue, "ALIAS", "EUR", "official-venue-alias-document");
        var dirtyCorrection = change("A", " RENAMED", "EUR", FirdsListingEvidence.LineChange.CORRECTION, 1);
        reconciliation.reconcile(RELEASE, RETRIEVED, List.of(original, dirtySymbol, dirtyAlias, dirtyCorrection),
                List.of(), List.of());

        var instrument = catalog.findByIsin(ISIN).orElseThrow().instrument().instrumentId();
        assertThat(catalog.findListingsByInstrumentId(instrument)).extracting(listing -> listing.symbol())
                .containsExactly("WORLD");
    }

    @Test
    void appliesPreviouslyQualifiedFutureRenameAndNewEvidenceDespiteALaterConflictingCfi() {
        var original = line("A", "ETFP", ETFP, "WORLD", "EUR", null);
        var scheduled = change("A", "RENAMED", "EUR", FirdsListingEvidence.LineChange.RENAME, 10);
        reconciliation.reconcile(RELEASE, RETRIEVED, List.of(original, scheduled), List.of(), List.of());
        var id = catalog.findByVenueCodeAndSymbol("ETFP", "WORLD").orElseThrow().listing().listingId();

        var later = RELEASE.plusWeeks(1);
        var laterRetrieval = RETRIEVED.plusSeconds(10 * 86400);
        census.publish(new FirdsCensus.Snapshot(new FirdsFull(later, List.of("next.zip")), laterRetrieval), sink -> {
            sink.accept(new FirdsReport(ISIN, "World", "CEOGES", "ETFP", "XOFF"));
            sink.accept(new FirdsReport(ISIN, "World", "CIOIES", "XMIL", "ETFP"));
        });
        reconciliation.reconcile(later, laterRetrieval,
                List.of(line("B", "XMIL", XMIL, "WORLD", "EUR", null)), List.of(), List.of());

        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "RENAMED").orElseThrow().listing().listingId())
                .isEqualTo(id);
        assertThat(catalog.findByVenueCodeAndSymbol("XMIL", "WORLD").orElseThrow().instrument().cfiGroup())
                .isEqualTo("CE");
    }

    @Test
    void doesNotApplyABackdatedRenameOverALaterVerifiedSnapshot() {
        var current = line("A", "ETFP", ETFP, "WORLD", "EUR", null);
        reconciliation.reconcile(RELEASE, RETRIEVED, List.of(current), List.of(), List.of());
        var confirmation = RELEASE.plusWeeks(1);
        var confirmationTime = RETRIEVED.plusSeconds(7 * 86400);
        publishEtfp(confirmation, confirmationTime);
        var confirmed = new FirdsListingEvidence.Line(ISIN, "ETFP", ETFP, "A", "WORLD", "EUR", "active", null,
                FirdsListingEvidence.LineChange.SNAPSHOT, new FirdsListingEvidence.Proof(
                        "fixture-official-reference", "confirmation", confirmationTime, null));
        reconciliation.reconcile(confirmation, confirmationTime, List.of(confirmed), List.of(), List.of());

        var later = RELEASE.plusWeeks(2);
        var laterTime = RETRIEVED.plusSeconds(14 * 86400);
        publishEtfp(later, laterTime);
        var olderRename = change("A", "STALE", "EUR", FirdsListingEvidence.LineChange.RENAME, 5);
        reconciliation.reconcile(later, laterTime, List.of(olderRename), List.of(), List.of());

        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "WORLD")).isPresent();
        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "STALE")).isEmpty();
    }

    private void publishEtfp(LocalDate date, Instant retrievedAt) {
        census.publish(new FirdsCensus.Snapshot(new FirdsFull(date, List.of("next.zip")), retrievedAt),
                sink -> sink.accept(new FirdsReport(ISIN, "World", "CEOGES", "ETFP", "XOFF")));
    }

    @Test
    void appliesOnlyEffectiveAttributedLifecycleEventsEvenAfterTheListingDisappearsFromTheFull() {
        reconciliation.reconcile(RELEASE, RETRIEVED, List.of(line("A", "ETFP", ETFP, "WORLD", "EUR", null)),
                List.of(), List.of());
        var id = catalog.findByVenueCodeAndSymbol("ETFP", "WORLD").orElseThrow().listing().listingId();
        var active = change("A", "WORLD", "EUR", FirdsListingEvidence.LineChange.SNAPSHOT, 1);
        var snapshot = new FirdsListingEvidence.Line(ISIN, "ETFP", ETFP, "A", "WORLD", "EUR", "delisted",
                null, FirdsListingEvidence.LineChange.SNAPSHOT, active.proof());
        var placeholder = new FirdsListingEvidence.Lifecycle(ISIN, "A", "delisted",
                new FirdsListingEvidence.Proof("fixture-official-reference", "placeholder", RETRIEVED, null));
        var otherIsin = new FirdsListingEvidence.Lifecycle("HK0405033157", "A", "delisted", proof("other-line"));
        var suspension = lifecycle("suspended", 2);
        reconciliation.reconcile(RELEASE, RETRIEVED, List.of(snapshot),
                List.of(placeholder, otherIsin, suspension), List.of());
        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "WORLD").orElseThrow().listing().status())
                .isEqualTo("active");

        var later = RELEASE.plusWeeks(1);
        var laterRetrieval = RETRIEVED.plusSeconds(7 * 86400);
        census.publish(new FirdsCensus.Snapshot(new FirdsFull(later, List.of("next.zip")), laterRetrieval),
                sink -> sink.accept(new FirdsReport("HK0405033157", "Yuexiu", "CBCIXS", "FRAV", null)));
        reconciliation.reconcile(later, laterRetrieval, List.of(), List.of(), List.of());
        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "WORLD").orElseThrow().listing().status())
                .isEqualTo("suspended");
        reconciliation.reconcile(later, laterRetrieval, List.of(), List.of(lifecycle("active", 3)), List.of());
        assertThat(catalog.findByVenueCodeAndSymbol("ETFP", "WORLD").orElseThrow().listing().status())
                .isEqualTo("active");
        reconciliation.reconcile(later, laterRetrieval, List.of(), List.of(lifecycle("delisted", 4)), List.of());
        var delisted = catalog.findByVenueCodeAndSymbol("ETFP", "WORLD").orElseThrow().listing();
        assertThat(delisted.listingId()).isEqualTo(id);
        assertThat(delisted.status()).isEqualTo("delisted");
    }

    private FirdsListingEvidence.Lifecycle lifecycle(String status, int effectiveDaysAfterRelease) {
        return new FirdsListingEvidence.Lifecycle(ISIN, "A", status, new FirdsListingEvidence.Proof(
                "fixture-official-reference", "lifecycle/" + status, RETRIEVED, RELEASE.plusDays(effectiveDaysAfterRelease)));
    }

    @Test
    void treatsSameDayDesignationAndRevocationFromOneAuthorityAsConflicting() {
        reconciliation.reconcile(RELEASE, RETRIEVED, List.of(line("A", "ETFP", ETFP, "WORLD", "EUR", null)),
                List.of(), List.of(primary("issuer", "A", 1), primary("issuer", null, 1)));

        assertPrimary();
    }

    @Test
    void retainsConflictingPrimaryEvidenceUntilAnEffectiveRevocationOrReplacement() {
        var first = line("A", "ETFP", ETFP, "WORLD", "EUR", null);
        var second = line("B", "XMIL", XMIL, "WORLD", "EUR", null);
        var issuerDesignation = primary("issuer", "A", 1);
        reconciliation.reconcile(RELEASE, RETRIEVED, List.of(first, second), List.of(), List.of(issuerDesignation));
        assertPrimary("ETFP:WORLD");

        var venueDesignation = primary("venue", "B", 1);
        var futureRevocation = primary("venue", null, 2);
        var undocumentedRevocation = new FirdsListingEvidence.Primary(ISIN, "issuer", null,
                new FirdsListingEvidence.Proof("fixture-official-reference", "unverified-revocation", RETRIEVED, null));
        reconciliation.reconcile(RELEASE, RETRIEVED, List.of(), List.of(),
                List.of(venueDesignation, futureRevocation, undocumentedRevocation));
        assertPrimary();

        reconciliation.reconcile(RELEASE, RETRIEVED.plusSeconds(86400), List.of(), List.of(), List.of());
        assertPrimary("ETFP:WORLD");

        var replacement = primary("issuer", "B", 3);
        reconciliation.reconcile(RELEASE, RETRIEVED.plusSeconds(2 * 86400), List.of(), List.of(),
                List.of(replacement, replacement, issuerDesignation));
        assertPrimary("XMIL:WORLD");
        assertThat(jdbc.queryForList("""
                select reference from firds_listing_primary_evidence
                where source = 'fixture-official-reference' and retrieved_at = ? order by reference
                """, String.class, Timestamp.from(RETRIEVED)))
                .containsExactly("issuer/A", "issuer/B", "unverified-revocation", "venue/B", "venue/null");
    }

    @Test
    void weeklyJobPassesOnlyAPublishedAndClassifiedFullToEnabledReferenceSources() {
        var later = RELEASE.plusWeeks(1);
        var laterRetrieval = RETRIEVED.plusSeconds(7 * 86400);
        var full = new FirdsFull(later, List.of("next.zip"));
        String isin = "HK0405033157";
        var report = new FirdsReport(isin, "Yuexiu", "CBCIXS", "XMIL", "ETFP");
        var firds = new FirdsSource() {
            public FirdsFull latest() {
                return full;
            }

            public void read(FirdsFull release, Consumer<FirdsReport> sink) {
                sink.accept(report);
            }
        };
        var qualified = new QualifiedFirdsListingSource() {
            public String providerCode() {
                return "fixture";
            }

            public boolean enabled() {
                return true;
            }

            public FirdsListingEvidence.Batch verify(FirdsCensus.Snapshot snapshot, FirdsCensus.Reports reports) {
                assertThat(snapshot.full()).isEqualTo(full);
                var published = new ArrayList<FirdsReport>();
                reports.transferTo(published::add);
                assertThat(published).containsExactly(report);
                assertThat(catalog.findByIsin(isin).orElseThrow().instrument().cfiGroup()).isEqualTo("CB");
                var evidence = new FirdsListingEvidence.Line(isin, "XMIL", XMIL, "XMIL/yuexiu", "YUE", "EUR",
                        "active", null, FirdsListingEvidence.LineChange.SNAPSHOT,
                        new FirdsListingEvidence.Proof("fixture", "official-line", laterRetrieval, null));
                return new FirdsListingEvidence.Batch(List.of(evidence), List.of(), List.of());
            }
        };
        var clock = Clock.fixed(laterRetrieval, ZoneOffset.UTC);
        var listings = new FirdsListingReconciliationJob(census, reconciliation, List.of(qualified), calls, clock);
        var job = new FirdsCensusJob(firds, census, clock, calls, listings);
        assertThat(catalog.findByIsin(isin)).isEmpty();
        job.run();
        assertThat(catalog.findByVenueCodeAndSymbol("XMIL", "YUE").orElseThrow().instrument().isin()).isEqualTo(isin);
    }

    private FirdsListingEvidence.Primary primary(String authority, String key, int daysAfterRelease) {
        return new FirdsListingEvidence.Primary(ISIN, authority, key, new FirdsListingEvidence.Proof(
                "fixture-official-reference", authority + "/" + key, RETRIEVED, RELEASE.plusDays(daysAfterRelease)));
    }

    private void assertPrimary(String... listings) {
        var instrument = catalog.findByIsin(ISIN).orElseThrow().instrument().instrumentId();
        assertThat(catalog.findListingsByInstrumentId(instrument)).filteredOn(listing -> listing.primary())
                .extracting(listing -> listing.venue().venueCode() + ":" + listing.symbol()).containsExactly(listings);
    }

    private FirdsListingEvidence.Line change(String key, String symbol, String currency,
            FirdsListingEvidence.LineChange change, int daysAfterRelease) {
        return new FirdsListingEvidence.Line(ISIN, "ETFP", ETFP, key, symbol, currency, "active", null, change,
                new FirdsListingEvidence.Proof("fixture-official-reference", "change/" + key + "/" + symbol,
                        RETRIEVED, RELEASE.plusDays(daysAfterRelease)));
    }

    private FirdsListingEvidence.Line line(String key, String mic, FirdsListingEvidence.Venue venue,
            String symbol, String currency, String aliasReference) {
        return new FirdsListingEvidence.Line(ISIN, mic, venue, key, symbol, currency, "active",
                aliasReference, FirdsListingEvidence.LineChange.SNAPSHOT, proof(venue.code() + "/" + key + "/" + mic));
    }

    private FirdsListingEvidence.Proof proof(String reference) {
        return new FirdsListingEvidence.Proof("fixture-official-reference", reference, RETRIEVED, RELEASE);
    }
}
