package com.lamprino.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.JsonNode;
import com.lamprino.marketdata.application.discovery.AcquisitionWorker;
import com.lamprino.marketdata.application.discovery.QualifiedAcquisitionProvider;
import com.lamprino.marketdata.application.ingestion.InstrumentReferenceMaintenance;
import com.lamprino.marketdata.application.ingestion.QualifiedInstrumentReferenceFeed;
import com.lamprino.marketdata.domain.firds.FirdsCensus;
import com.lamprino.marketdata.domain.firds.FirdsFull;
import com.lamprino.marketdata.domain.firds.FirdsReport;
import com.lamprino.marketdata.domain.model.AcquisitionEvidence;
import com.lamprino.marketdata.domain.model.AcquisitionEvidence.Line;
import com.lamprino.marketdata.domain.repository.InstrumentReferenceRepository.Evidence;
import com.lamprino.marketdata.domain.repository.InstrumentReferenceRepository.Target;
import com.lamprino.marketdata.domain.repository.UniverseMembershipRepository;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AcquisitionIT {
    private static final String REQUESTS = "/instrument-discovery-requests";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @Autowired AcquisitionWorker worker;
    @Autowired UniverseMembershipRepository memberships;
    @Autowired FirdsCensus census;
    @Autowired InstrumentReferenceMaintenance references;
    @MockitoBean QualifiedAcquisitionProvider fixture;

    @BeforeEach
    void setup() {
        db.execute("truncate instrument_discovery_request, financial_instrument, venue, data_provider, firds_full cascade");
        db.update("insert into data_provider values ('fixture', 'Fixture', true, now(), now())");
        db.update("insert into venue values ('XETR','Xetra','DE','Europe/Berlin','XETR', now(), now())");
        when(fixture.providerCode()).thenReturn("fixture");
        when(fixture.acquisitionEnabled()).thenReturn(true);
    }

    @Test
    void verifiesOutsideFirdsReferenceRefreshOnlyWhenTheAcquiredInstrumentIsEnrolled() {
        when(fixture.verify("VWCE.DE"))
                .thenReturn(evidence(new Line("IE00BK5BQT80", "XETR", "VWCE", "EUR", "active")));
        var request = submit(Map.of("provider", "fixture", "provider_identifier", "VWCE.DE"));
        worker.processNext();
        var result = status(request).path("result");
        var instrument = UUID.fromString(result.path("instrument_id").asText());
        var listing = UUID.fromString(result.path("listing_id").asText());
        var attempts = new ArrayList<Target>();
        QualifiedInstrumentReferenceFeed feed = new QualifiedInstrumentReferenceFeed() {
            public String providerCode() { return "fixture"; }
            public String cron() { return "0 0 6 * * *"; }
            public Optional<Evidence> verify(Target target) {
                attempts.add(target);
                return Optional.of(new Evidence("IE00BK5BQT80", "Verified name", "active", "fixture:refresh"));
            }
        };
        references.run(feed);
        assertThat(attempts).isEmpty();
        http.put("/instruments/{id}/universe-membership", Map.of("member", true), instrument);
        references.run(feed);
        assertThat(attempts).containsExactly(new Target(instrument, "IE00BK5BQT80", "VWCE.DE"));
        assertThat(http.getForObject("/instruments/{id}", JsonNode.class, instrument).path("name").asText())
                .isEqualTo("Verified name");
        assertThat(memberships.findListingMembership(listing).orElseThrow().universeMember()).isFalse();
        http.put("/instruments/{id}/universe-membership", Map.of("member", false), instrument);
        references.run(feed);
        assertThat(attempts).hasSize(1);
        assertThat(http.getForObject("/instruments/{id}", JsonNode.class, instrument).path("name").asText())
                .isEqualTo("Verified name");
    }

    @Test
    void selectedCandidateIsReverifiedAndDirectRetryPreservesBothMemberships() {
        var request = submit(Map.of("provider", "fixture", "provider_identifier", "VWCE.DE",
                "isin", "US0378331005", "symbol", "wrong", "already_known", true,
                "known_listing_id", UUID.randomUUID()));
        when(fixture.verify("VWCE.DE")).thenAnswer(invocation -> {
            assertThat(status(request).path("status").asText()).isEqualTo("running");
            return evidence(new Line("IE00BK5BQT80", "XETR", "VWCE", "EUR", "active"));
        });
        worker.processNext();
        var completed = status(request);
        assertThat(completed.path("status").asText()).isEqualTo("completed");
        assertThat(completed.hasNonNull("completed_at")).isTrue();
        var result = completed.path("result");
        UUID instrument = UUID.fromString(result.path("instrument_id").asText());
        UUID listing = UUID.fromString(result.path("listing_id").asText());
        var lookup = http.getForObject("/instruments/lookup?provider=fixture&provider_identifier=VWCE.DE", JsonNode.class);
        assertThat(lookup.at("/listing/listing_id").asText()).isEqualTo(listing.toString());
        assertThat(lookup.at("/listing/symbol").asText()).isEqualTo("VWCE");
        assertMembership(instrument, listing, false);
        http.put("/instruments/{id}/universe-membership", Map.of("member", true), instrument);
        http.put("/listings/{id}/universe-membership", Map.of("member", true), listing);
        doReturn(evidence(new Line("IE00BK5BQT80", "XETR", "VWCE", "EUR", "active")))
                .when(fixture).verify("VWCE.DE");
        var retry = submit(Map.of("provider", "fixture", "provider_identifier", "VWCE.DE"));
        worker.processNext();
        assertThat(status(retry).path("result")).isEqualTo(result);
        assertMembership(instrument, listing, true);
    }

    private AcquisitionEvidence evidence(Line line) {
        return new AcquisitionEvidence("VWCE.DE", "IE00BK5BQT80", "Vanguard", "etf", "active",
                AcquisitionEvidence.Target.LISTING, line, "fixture:1");
    }

    private void assertMembership(UUID instrument, UUID listing, boolean expected) {
        assertThat(memberships.findFinancialInstrumentMembership(instrument).orElseThrow().universeMember())
                .isEqualTo(expected);
        assertThat(memberships.findListingMembership(listing).orElseThrow().universeMember()).isEqualTo(expected);
    }

    @Test
    void directRequestForUnknownProviderMovesFromPendingToFailed() {
        var state = submit(Map.of("provider", "unknown", "provider_identifier", "VWCE.DE"));
        assertThat(state.path("status").asText()).isEqualTo("pending");
        assertThat(state.hasNonNull("created_at")).isTrue();
        assertThat(state.path("completed_at").isNull()).isTrue();
        assertThat(http.getForEntity(REQUESTS + "/" + UUID.randomUUID(), String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        worker.processNext();

        var failed = status(state);
        assertThat(failed.path("status").asText()).isEqualTo("failed");
        assertThat(failed.path("failure_reason").asText()).isEqualTo("provider_unavailable");
        assertThat(failed.hasNonNull("completed_at")).isTrue();
        verify(fixture, never()).verify("VWCE.DE");
    }

    @Test
    void lineForAnotherIsinDoesNotCreateListingOrBindListingIdentifier() {
        when(fixture.verify("VWCE.DE"))
                .thenReturn(evidence(new Line("US0378331005", "XETR", "VWCE", "EUR", "active")));
        var request = submit(Map.of("provider", "fixture", "provider_identifier", "VWCE.DE"));

        worker.processNext();

        var completed = status(request);
        assertThat(completed.path("status").asText()).isEqualTo("completed");
        assertThat(completed.at("/result/instrument_id").isTextual()).isTrue();
        assertThat(completed.at("/result/listing_id").isNull()).isTrue();
        assertThat(http.getForEntity("/instruments/lookup?isin=IE00BK5BQT80", String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(http.getForEntity("/instruments/lookup?venue_code=XETR&symbol=VWCE", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(http.getForEntity("/instruments/lookup?provider=fixture&provider_identifier=VWCE.DE", String.class)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void evidenceForAnotherIdentifierCannotAdmitCanonicalRecords() {
        when(fixture.verify("DIFFERENT")).thenReturn(evidence(new Line("IE00BK5BQT80", "XETR", "VWCE", "EUR", "active")));
        var request = submit(Map.of("provider", "fixture", "provider_identifier", "DIFFERENT"));

        worker.processNext();

        var failed = status(request);
        assertThat(failed.path("status").asText()).isEqualTo("failed");
        assertThat(failed.path("failure_reason").asText()).isEqualTo("unverified_identity");
        assertThat(failed.path("result").isNull()).isTrue();
        assertThat(failed.hasNonNull("completed_at")).isTrue();
        assertThat(http.getForEntity("/instruments/lookup?isin=IE00BK5BQT80", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void verificationCannotReassignAnExistingProviderIdentifierEvenWithoutAVerifiedLine() {
        when(fixture.verify("VWCE.DE")).thenReturn(evidence(new Line("IE00BK5BQT80", "XETR", "VWCE", "EUR", "active")));
        var original = submit(Map.of("provider", "fixture", "provider_identifier", "VWCE.DE"));
        worker.processNext();
        var result = status(original).path("result");
        assertThat(result.path("listing_id").isTextual()).isTrue();

        when(fixture.verify("VWCE.DE")).thenReturn(new AcquisitionEvidence(
                "VWCE.DE", "US0378331005", "Apple", "stock", "active",
                AcquisitionEvidence.Target.LISTING, null, "fixture:2"));
        var retry = submit(Map.of("provider", "fixture", "provider_identifier", "VWCE.DE"));
        worker.processNext();

        var failed = status(retry);
        assertThat(failed.path("status").asText()).isEqualTo("failed");
        assertThat(failed.path("failure_reason").asText()).isEqualTo("identity_conflict");
        assertThat(http.getForEntity("/instruments/lookup?isin=US0378331005", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        var lookup = http.getForObject("/instruments/lookup?provider=fixture&provider_identifier=VWCE.DE", JsonNode.class);
        assertThat(lookup.at("/listing/listing_id")).isEqualTo(result.path("listing_id"));
    }

    @Test
    void rejectsLegacyUniverseFlag() {
        var response = http.postForEntity(REQUESTS,
                Map.of("provider", "fixture", "provider_identifier", "VWCE.DE", "add_to_universe", false), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().at("/error/code").asText()).isEqualTo("invalid_request");
    }

    @Test
    void ingestionEnablementAloneDoesNotAllowAcquisition() {
        when(fixture.acquisitionEnabled()).thenReturn(false);
        var request = submit(Map.of("provider", "fixture", "provider_identifier", "VWCE.DE"));

        worker.processNext();

        assertThat(status(request).path("failure_reason").asText()).isEqualTo("provider_unavailable");
        verify(fixture, never()).verify("VWCE.DE");
    }

    @Test
    void attachesVerifiedListingToExistingFirdsClassifiedFund() {
        String isin = "HK0405033157";
        var full = new FirdsFull(LocalDate.parse("2026-12-19"), List.of("fixture.zip"));
        census.publish(new FirdsCensus.Snapshot(full, Instant.parse("2026-12-20T01:00:00Z")),
                sink -> sink.accept(new FirdsReport(isin, "Yuexiu", "CBCIXS", "XETR", "XETR")));
        var original = http.getForObject("/instruments/lookup?isin=" + isin, JsonNode.class);
        assertThat(original.at("/instrument/cfi_group").asText()).isEqualTo("CB");
        UUID instrument = UUID.fromString(original.path("instrument_id").asText());
        when(fixture.verify("YUE.DE")).thenReturn(new AcquisitionEvidence("YUE.DE", isin, "Yuexiu",
                "collective_investment_vehicle", "active", AcquisitionEvidence.Target.LISTING,
                new Line(isin, "XETR", "YUE", "EUR", "active"), "fixture:yue"));

        var request = submit(Map.of("provider", "fixture", "provider_identifier", "YUE.DE"));
        worker.processNext();

        var result = status(request).path("result");
        assertThat(result.path("instrument_id").asText()).isEqualTo(instrument.toString());
        var lookup = http.getForObject("/instruments/lookup?provider=fixture&provider_identifier=YUE.DE", JsonNode.class);
        assertThat(lookup.at("/instrument/cfi_group").asText()).isEqualTo("CB");
        assertThat(lookup.at("/listing/listing_id")).isEqualTo(result.path("listing_id"));
        assertThat(memberships.findFinancialInstrumentMembership(instrument).orElseThrow().universeMember()).isTrue();
        UUID listing = UUID.fromString(result.path("listing_id").asText());
        assertThat(memberships.findListingMembership(listing).orElseThrow().universeMember()).isFalse();
    }

    private JsonNode submit(Map<String, ?> body) {
        var response = http.postForEntity(REQUESTS, body, JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody().path("status").asText()).isEqualTo("pending");
        return status(response.getBody());
    }

    private JsonNode status(JsonNode request) {
        return http.getForObject(REQUESTS + "/" + request.path("request_id").asText(), JsonNode.class);
    }
}
