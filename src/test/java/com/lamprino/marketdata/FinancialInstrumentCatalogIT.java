package com.lamprino.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class FinancialInstrumentCatalogIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final UUID instrumentId = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private final UUID listingId = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("delete from adjusted_price");
        jdbcTemplate.update("delete from observed_price");
        jdbcTemplate.update("delete from dividend");
        jdbcTemplate.update("delete from corporate_action");
        jdbcTemplate.update("delete from backfill_request");
        jdbcTemplate.update("delete from provider_identifier");
        jdbcTemplate.update("delete from listing");
        jdbcTemplate.update("delete from venue");
        jdbcTemplate.update("delete from etf_metadata");
        jdbcTemplate.update("delete from bond_metadata");
        jdbcTemplate.update("delete from financial_instrument");
        jdbcTemplate.update("delete from data_provider");

        OffsetDateTime now = OffsetDateTime.parse("2026-06-01T10:00:00Z");
        jdbcTemplate.update("""
                insert into financial_instrument (
                  id, instrument_type, name, isin, issuer, issuer_country, status,
                  data_availability, data_availability_reason, universe_member,
                  sync_enabled, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, instrumentId, "etf", "Vanguard FTSE All-World UCITS ETF", "IE00BK5BQT80",
                null, null, "active", "available", null, true, true, now, now);
        jdbcTemplate.update("""
                insert into venue (venue_code, name, country, timezone, calendar_code, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?)
                """, "XETR", "Xetra", "DE", "Europe/Berlin", "XETR", now, now);
        jdbcTemplate.update("""
                insert into listing (
                  id, financial_instrument_id, venue_code, symbol, currency_code, status,
                  preferred, data_availability, data_availability_reason, universe_member,
                  sync_enabled, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, listingId, instrumentId, "XETR", "VWCE", "EUR", "active", true,
                "available", null, true, true, now, now);
        jdbcTemplate.update("""
                insert into data_provider (provider_code, name, enabled, created_at, updated_at)
                values (?, ?, ?, ?, ?)
                """, "yahoo", "Yahoo Finance", true, now, now);
        jdbcTemplate.update("""
                insert into provider_identifier (
                  id, provider_code, provider_identifier, financial_instrument_id, listing_id, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?)
                """, UUID.fromString("44444444-4444-4444-4444-444444444444"), "yahoo", "VWCE.DE", null, listingId, now, now);
    }

    @Test
    void looksUpFinancialInstrumentByIsin() {
        ResponseEntity<Map> response = restTemplate.getForEntity("/instruments/lookup?isin={isin}", Map.class, "IE00BK5BQT80");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("matched_by", "isin");
        assertThat(response.getBody()).containsKey("instrument");
        assertThat(response.getBody()).containsEntry("listing", null);
    }

    @Test
    void rejectsDuplicateIsinWhenPresent() {
        OffsetDateTime now = OffsetDateTime.parse("2026-06-01T10:00:00Z");

        assertThatThrownBy(() -> jdbcTemplate.update("""
                insert into financial_instrument (
                  id, instrument_type, name, isin, status, data_availability,
                  universe_member, sync_enabled, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.fromString("55555555-5555-5555-5555-555555555555"), "etf",
                "Duplicate ISIN ETF", "IE00BK5BQT80", "active", "available", false, true, now, now))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void looksUpFinancialInstrumentByVenueAndListingSymbol() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/lookup?venue_code={venueCode}&symbol={symbol}", Map.class, "XETR", "VWCE");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("matched_by", "venue_symbol");
        Map<?, ?> listing = (Map<?, ?>) response.getBody().get("listing");
        assertThat(listing.get("listing_id")).isEqualTo(listingId.toString());
        assertThat(listing.get("venue_code")).isEqualTo("XETR");
        assertThat(listing.get("symbol")).isEqualTo("VWCE");
    }

    @Test
    void rejectsDuplicateListingSymbolsWithinVenue() {
        OffsetDateTime now = OffsetDateTime.parse("2026-06-01T10:00:00Z");

        assertThatThrownBy(() -> jdbcTemplate.update("""
                insert into listing (
                  id, financial_instrument_id, venue_code, symbol, currency_code, status,
                  preferred, data_availability, universe_member, sync_enabled, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.fromString("66666666-6666-6666-6666-666666666666"), instrumentId,
                "XETR", "VWCE", "EUR", "active", false, "available", false, true, now, now))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void looksUpFinancialInstrumentByProviderIdentifier() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/lookup?provider={provider}&provider_identifier={providerIdentifier}",
                Map.class, "yahoo", "VWCE.DE");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("matched_by", "provider_identifier");
        Map<?, ?> listing = (Map<?, ?>) response.getBody().get("listing");
        assertThat(listing.get("listing_id")).isEqualTo(listingId.toString());
    }

    @Test
    void returnsNotFoundWhenExactLookupDoesNotMatchALocalResource() {
        ResponseEntity<Map> response = restTemplate.getForEntity("/instruments/lookup?isin={isin}", Map.class, "missing");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        Map<?, ?> error = (Map<?, ?>) response.getBody().get("error");
        assertThat(error.get("code")).isEqualTo("instrument_not_found");
    }

    @Test
    void searchesFinancialInstrumentsFromLocalDataOnly() {
        ResponseEntity<Map> response = restTemplate.getForEntity("/instruments/search?q=vwce", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsKey("items");
        assertThat((Iterable<?>) response.getBody().get("items"))
                .singleElement()
                .satisfies(item -> {
                    Map<?, ?> instrument = (Map<?, ?>) item;
                    assertThat(instrument.get("instrument_id")).isEqualTo(instrumentId.toString());
                    assertThat(instrument.get("name")).isEqualTo("Vanguard FTSE All-World UCITS ETF");
                    assertThat(instrument.get("instrument_type")).isEqualTo("etf");
                    assertThat(instrument.get("isin")).isEqualTo("IE00BK5BQT80");
                    assertThat(instrument.get("status")).isEqualTo("active");
                    assertThat((Iterable<?>) instrument.get("listings"))
                            .singleElement()
                            .satisfies(listingItem -> {
                                Map<?, ?> listing = (Map<?, ?>) listingItem;
                                assertThat(listing.get("listing_id")).isEqualTo(listingId.toString());
                                assertThat(listing.get("venue_code")).isEqualTo("XETR");
                                assertThat(listing.get("symbol")).isEqualTo("VWCE");
                                assertThat(listing.get("preferred")).isEqualTo(true);
                            });
                });
    }

    @Test
    void listsFinancialInstrumentListingsWithVenueMarketCalendarFields() {
        OffsetDateTime now = OffsetDateTime.parse("2026-06-01T10:00:00Z");
        UUID milanListingId = UUID.fromString("77777777-7777-7777-7777-777777777777");
        jdbcTemplate.update("""
                insert into venue (venue_code, name, country, timezone, calendar_code, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?)
                """, "XMIL", "Borsa Italiana", "IT", "Europe/Rome", "XMIL", now, now);
        jdbcTemplate.update("""
                insert into listing (
                  id, financial_instrument_id, venue_code, symbol, currency_code, status,
                  preferred, data_availability, data_availability_reason, universe_member,
                  sync_enabled, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, milanListingId, instrumentId, "XMIL", "VWCE", "EUR", "suspended", false,
                "stale", "market_calendar_closed", false, true, now, now);

        ResponseEntity<Map> response = restTemplate.getForEntity("/instruments/{id}/listings", Map.class, instrumentId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat((Iterable<?>) response.getBody().get("items"))
                .hasSize(2)
                .anySatisfy(item -> {
                    Map<?, ?> listing = (Map<?, ?>) item;
                    assertThat(listing.get("listing_id")).isEqualTo(listingId.toString());
                    assertThat(listing.get("symbol")).isEqualTo("VWCE");
                    assertThat(listing.get("currency")).isEqualTo("EUR");
                    assertThat(listing.get("status")).isEqualTo("active");
                    assertThat(listing.get("preferred")).isEqualTo(true);
                    assertThat(listing.get("data_availability")).isEqualTo("available");
                    assertThat(listing.get("data_availability_reason")).isNull();
                    Map<?, ?> venue = (Map<?, ?>) listing.get("venue");
                    assertThat(venue.get("venue_code")).isEqualTo("XETR");
                    assertThat(venue.get("name")).isEqualTo("Xetra");
                    assertThat(venue.get("country")).isEqualTo("DE");
                    assertThat(venue.get("timezone")).isEqualTo("Europe/Berlin");
                    assertThat(venue.get("calendar_code")).isEqualTo("XETR");
                    assertThat(listing.containsKey("name")).isFalse();
                    assertThat(listing.containsKey("isin")).isFalse();
                    assertThat(listing.containsKey("instrument_type")).isFalse();
                })
                .anySatisfy(item -> {
                    Map<?, ?> listing = (Map<?, ?>) item;
                    assertThat(listing.get("listing_id")).isEqualTo(milanListingId.toString());
                    assertThat(listing.get("status")).isEqualTo("suspended");
                    Map<?, ?> venue = (Map<?, ?>) listing.get("venue");
                    assertThat(venue.get("venue_code")).isEqualTo("XMIL");
                    assertThat(venue.get("calendar_code")).isEqualTo("XMIL");
                });
    }

    @Test
    void returnsNotFoundWhenListingParentFinancialInstrumentIsMissing() {
        UUID missingId = UUID.fromString("33333333-3333-3333-3333-333333333333");

        ResponseEntity<Map> response = restTemplate.getForEntity("/instruments/{id}/listings", Map.class, missingId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        Map<?, ?> error = (Map<?, ?>) response.getBody().get("error");
        assertThat(error.get("code")).isEqualTo("instrument_not_found");
    }

    @Test
    void returnsFreshestLatestListingPriceWithDataProvenance() {
        OffsetDateTime retrievedAt = OffsetDateTime.parse("2026-06-02T18:10:00Z");
        insertObservedPrice("2026-06-01", "final", "8.10", "8.20", "8.05", "8.18", "8.12", "1200000", retrievedAt.minusDays(1));
        insertObservedPrice("2026-06-02", "provisional", "8.18", "8.30", "8.15", "8.25", null, "900000", retrievedAt);

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/listings/{id}/prices/latest", Map.class, listingId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("listing_id", listingId.toString());
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("date", "2026-06-02");
        assertThat(response.getBody()).containsEntry("price", 8.25);
        assertThat(response.getBody()).containsEntry("price_kind", "close");
        assertThat(response.getBody()).containsEntry("close", 8.25);
        assertThat(response.getBody()).containsEntry("currency", "EUR");
        assertThat(response.getBody()).containsEntry("status", "provisional");
        assertThat(response.getBody()).containsEntry("data_availability", "available");
        assertThat(response.getBody()).containsEntry("data_availability_reason", null);
        assertThat(response.getBody()).containsEntry("data_provider", "yahoo");
        assertThat(response.getBody()).containsEntry("retrieved_at", "2026-06-02T18:10:00Z");
    }

    @Test
    void canRequestLatestFinalListingPriceOnly() {
        OffsetDateTime retrievedAt = OffsetDateTime.parse("2026-06-02T18:10:00Z");
        insertObservedPrice("2026-06-01", "final", "8.10", "8.20", "8.05", "8.18", "8.12", "1200000", retrievedAt.minusDays(1));
        insertObservedPrice("2026-06-02", "provisional", "8.18", "8.30", "8.15", "8.25", null, "900000", retrievedAt);

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/listings/{id}/prices/latest?status=final", Map.class, listingId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("date", "2026-06-01");
        assertThat(response.getBody()).containsEntry("status", "final");
        assertThat(response.getBody()).containsEntry("price", 8.18);
    }

    @Test
    void returnsLatestFinancialInstrumentPriceThroughPreferredListing() {
        OffsetDateTime retrievedAt = OffsetDateTime.parse("2026-06-02T18:10:00Z");
        insertObservedPrice("2026-06-01", "final", "8.10", "8.20", "8.05", "8.18", "8.12", "1200000", retrievedAt.minusDays(1));
        insertObservedPrice("2026-06-02", "provisional", "8.18", "8.30", "8.15", "8.25", null, "900000", retrievedAt);

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/prices/latest", Map.class, instrumentId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("listing_id", listingId.toString());
        assertThat(response.getBody()).containsEntry("date", "2026-06-02");
        assertThat(response.getBody()).containsEntry("price", 8.25);
        assertThat(response.getBody()).containsEntry("price_kind", "close");
        assertThat(response.getBody()).containsEntry("status", "provisional");
        assertThat(response.getBody()).containsEntry("data_availability", "available");
        assertThat(response.getBody()).containsEntry("data_availability_reason", null);
        assertThat(response.getBody()).containsEntry("data_provider", "yahoo");
        assertThat(response.getBody()).containsEntry("retrieved_at", "2026-06-02T18:10:00Z");
    }

    @Test
    void canRequestLatestFinalFinancialInstrumentPriceOnly() {
        OffsetDateTime retrievedAt = OffsetDateTime.parse("2026-06-02T18:10:00Z");
        insertObservedPrice("2026-06-01", "final", "8.10", "8.20", "8.05", "8.18", "8.12", "1200000", retrievedAt.minusDays(1));
        insertObservedPrice("2026-06-02", "provisional", "8.18", "8.30", "8.15", "8.25", null, "900000", retrievedAt);

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/prices/latest?status=final", Map.class, instrumentId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("listing_id", listingId.toString());
        assertThat(response.getBody()).containsEntry("date", "2026-06-01");
        assertThat(response.getBody()).containsEntry("status", "final");
        assertThat(response.getBody()).containsEntry("price", 8.18);
    }

    @Test
    void preservesListingLevelDataAvailabilityForLatestFinancialInstrumentPrice() {
        jdbcTemplate.update("""
                update listing
                set data_availability = ?, data_availability_reason = ?
                where id = ?
                """, "unavailable", "provider_unavailable", listingId);

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/prices/latest", Map.class, instrumentId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("listing_id", listingId.toString());
        assertThat(response.getBody()).containsEntry("price", null);
        assertThat(response.getBody()).containsEntry("data_availability", "unavailable");
        assertThat(response.getBody()).containsEntry("data_availability_reason", "provider_unavailable");
        assertThat(response.getBody()).containsEntry("data_provider", null);
    }

    @Test
    void returnsDataAvailabilityWhenNoPreferredListingCanBeSelected() {
        OffsetDateTime now = OffsetDateTime.parse("2026-06-01T10:00:00Z");
        jdbcTemplate.update("update listing set preferred = false where id = ?", listingId);
        jdbcTemplate.update("""
                insert into venue (venue_code, name, country, timezone, calendar_code, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?)
                """, "XMIL", "Borsa Italiana", "IT", "Europe/Rome", "XMIL", now, now);
        jdbcTemplate.update("""
                insert into listing (
                  id, financial_instrument_id, venue_code, symbol, currency_code, status,
                  preferred, data_availability, data_availability_reason, universe_member,
                  sync_enabled, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.fromString("77777777-7777-7777-7777-777777777777"), instrumentId,
                "XMIL", "VWCE", "EUR", "active", false, "available", null, true, true, now, now);

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/prices/latest", Map.class, instrumentId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("listing_id", null);
        assertThat(response.getBody()).containsEntry("price", null);
        assertThat(response.getBody()).containsEntry("data_availability", "unavailable");
        assertThat(response.getBody()).containsEntry("data_availability_reason", "no_preferred_listing");
    }

    @Test
    void returnsNotFoundWhenLatestFinancialInstrumentPriceInstrumentIsMissing() {
        UUID missingId = UUID.fromString("33333333-3333-3333-3333-333333333333");

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/prices/latest", Map.class, missingId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        Map<?, ?> error = (Map<?, ?>) response.getBody().get("error");
        assertThat(error.get("code")).isEqualTo("instrument_not_found");
    }

    @Test
    void returnsDataAvailabilityWhenExistingListingHasNoUsablePrice() {
        jdbcTemplate.update("""
                update listing
                set data_availability = ?, data_availability_reason = ?
                where id = ?
                """, "unavailable", "provider_unavailable", listingId);

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/listings/{id}/prices/latest", Map.class, listingId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("listing_id", listingId.toString());
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("price", null);
        assertThat(response.getBody()).containsEntry("data_availability", "unavailable");
        assertThat(response.getBody()).containsEntry("data_availability_reason", "provider_unavailable");
        assertThat(response.getBody()).containsEntry("date", null);
        assertThat(response.getBody()).containsEntry("data_provider", null);
    }

    @Test
    void returnsNotFoundWhenLatestPriceListingIsMissing() {
        UUID missingId = UUID.fromString("33333333-3333-3333-3333-333333333333");

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/listings/{id}/prices/latest", Map.class, missingId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        Map<?, ?> error = (Map<?, ?>) response.getBody().get("error");
        assertThat(error.get("code")).isEqualTo("listing_not_found");
    }

    @Test
    void distinguishesMissingListingFromUnavailableAdjustedHistoryDespiteAdjustedClose() {
        insertObservedPrice("2026-06-01", "final", "8", "9", "7", "8.18", "8.12", "120",
                OffsetDateTime.parse("2026-06-01T18:10:00Z"));
        String path = "/listings/{id}/prices/adjusted?from=2026-06-01&to=2026-06-01";
        ResponseEntity<Map> known = restTemplate.getForEntity(path, Map.class, listingId);
        assertThat(known.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(known.getBody()).containsEntry("data_availability", "unavailable")
                .containsEntry("data_availability_reason", "no_adjusted_price_history")
                .containsEntry("items", List.of());

        ResponseEntity<Map> missing = restTemplate.getForEntity(path, Map.class, UUID.randomUUID());
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat((Map) missing.getBody().get("error")).containsEntry("code", "listing_not_found");
    }

    @Test
    void adjustedBarsKeepTheirSessionAndSourceWithoutChangingObservedHistoryOrFinalClose() {
        jdbcTemplate.update("""
                insert into data_provider (provider_code, name, enabled, created_at, updated_at)
                values ('fixture', 'Fixture', false, now(), now())
                """);
        UUID other = UUID.randomUUID();
        jdbcTemplate.update("""
                insert into listing (id, financial_instrument_id, venue_code, symbol, currency_code,
                    status, data_availability, created_at, updated_at)
                values (?, ?, 'XETR', 'OTHER', 'USD', 'active', 'available', now(), now())
                """, other, instrumentId);
        insertObservedPrice("2026-06-02", "final", "8", "9", "7", "8.18", "8.12", "120",
                OffsetDateTime.parse("2026-06-02T18:10:00Z"));
        jdbcTemplate.update("""
                insert into adjusted_price (listing_id, price_date, open, high, low, close, volume,
                    ohlc_adjustment_basis, volume_treatment, methodology, venue_differences,
                    data_provider_code, retrieved_at)
                select ?, session_date, 4.10, 4.20, 4.00, 4.15, 240, 'splits', 'unadjusted',
                    'Backward split adjustment', 'Excludes closing auction', 'fixture', '2026-06-04T00:10:00Z'
                from (values (date '2026-06-03'), (date '2026-06-01'), (date '2026-05-29')) d(session_date)
                """, listingId);

        String path = "/listings/{id}/prices/adjusted?from=2026-06-01&to=2026-06-03";
        Map adjusted = restTemplate.getForObject(path, Map.class, listingId);
        assertThat(adjusted).containsEntry("currency", "EUR").containsEntry("listing_id", listingId.toString())
                .containsEntry("instrument_id", instrumentId.toString()).containsEntry("data_availability", "available");
        var bars = (List<?>) adjusted.get("items");
        assertThat(bars).hasSize(2);
        assertThat((Map) bars.getFirst()).containsEntry("date", "2026-06-01");
        assertThat((Map) bars.getLast()).containsEntry("date", "2026-06-03")
                .containsEntry("open", 4.1).containsEntry("high", 4.2).containsEntry("low", 4.0)
                .containsEntry("close", 4.15).containsEntry("volume", 240)
                .containsEntry("ohlc_adjustment_basis", "splits").containsEntry("volume_treatment", "unadjusted")
                .containsEntry("methodology", "Backward split adjustment")
                .containsEntry("venue_differences", "Excludes closing auction")
                .containsEntry("data_provider", "fixture").containsEntry("retrieved_at", "2026-06-04T00:10:00Z");
        assertThat(restTemplate.getForObject(path, Map.class, other))
                .containsEntry("currency", "USD").containsEntry("items", List.of());

        Map observed = restTemplate.getForObject("/listings/{id}/prices?from=2026-06-01&to=2026-06-03",
                Map.class, listingId);
        assertThat((List<?>) observed.get("items")).singleElement().satisfies(item ->
                assertThat((Map) item).containsEntry("close", 8.18).containsEntry("adjusted_close", 8.12));
        assertThat(restTemplate.getForObject("/listings/{id}/prices/latest?status=final", Map.class, listingId))
                .containsEntry("price", 8.18).containsEntry("date", "2026-06-02");
    }

    @Test
    void returnsHistoricalObservedPricesForListingDateRange() {
        OffsetDateTime retrievedAt = OffsetDateTime.parse("2026-06-03T18:10:00Z");
        insertObservedPrice("2026-06-01", "final", "8.10", "8.20", "8.05", "8.18", "8.12", "1200000", retrievedAt.minusDays(2));
        insertObservedPrice("2026-06-02", "final", "8.18", "8.30", "8.15", "8.25", null, "900000", retrievedAt.minusDays(1));
        insertObservedPrice("2026-06-03", "provisional", "8.25", "8.40", "8.20", "8.38", "8.31", "1500000", retrievedAt);

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/listings/{id}/prices?from={from}&to={to}", Map.class,
                listingId, "2026-06-02", "2026-06-03");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("listing_id", listingId.toString());
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("currency", "EUR");
        assertThat((Iterable<?>) response.getBody().get("items"))
                .hasSize(2)
                .anySatisfy(item -> {
                    Map<?, ?> price = (Map<?, ?>) item;
                    assertThat(price.get("date")).isEqualTo("2026-06-02");
                    assertThat(price.get("open")).isEqualTo(8.18);
                    assertThat(price.get("high")).isEqualTo(8.30);
                    assertThat(price.get("low")).isEqualTo(8.15);
                    assertThat(price.get("close")).isEqualTo(8.25);
                    assertThat(price.get("adjusted_close")).isNull();
                    assertThat(price.get("volume")).isEqualTo(900000);
                    assertThat(price.get("status")).isEqualTo("final");
                    assertThat(price.get("data_provider")).isEqualTo("yahoo");
                    assertThat(price.get("retrieved_at")).isEqualTo("2026-06-02T18:10:00Z");
                })
                .anySatisfy(item -> {
                    Map<?, ?> price = (Map<?, ?>) item;
                    assertThat(price.get("date")).isEqualTo("2026-06-03");
                    assertThat(price.get("adjusted_close")).isEqualTo(8.31);
                    assertThat(price.get("status")).isEqualTo("provisional");
                });
    }

    @Test
    void returnsEmptyHistoricalPriceRangeForExistingListing() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/listings/{id}/prices?from={from}&to={to}", Map.class,
                listingId, "2026-06-01", "2026-06-30");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("listing_id", listingId.toString());
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("currency", "EUR");
        assertThat(response.getBody()).containsEntry("data_availability", "available");
        assertThat((Iterable<?>) response.getBody().get("items")).isEmpty();
    }

    @Test
    void returnsHistoricalObservedPricesForFinancialInstrumentThroughPreferredListing() {
        OffsetDateTime retrievedAt = OffsetDateTime.parse("2026-06-03T18:10:00Z");
        insertObservedPrice("2026-06-01", "final", "8.10", "8.20", "8.05", "8.18", "8.12", "1200000", retrievedAt.minusDays(2));
        insertObservedPrice("2026-06-02", "final", "8.18", "8.30", "8.15", "8.25", null, "900000", retrievedAt.minusDays(1));
        insertObservedPrice("2026-06-03", "provisional", "8.25", "8.40", "8.20", "8.38", "8.31", "1500000", retrievedAt);

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/prices?from={from}&to={to}", Map.class,
                instrumentId, "2026-06-02", "2026-06-03");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("listing_id", listingId.toString());
        assertThat(response.getBody()).containsEntry("currency", "EUR");
        assertThat(response.getBody()).containsEntry("data_availability", "available");
        assertThat((Iterable<?>) response.getBody().get("items"))
                .hasSize(2)
                .anySatisfy(item -> {
                    Map<?, ?> price = (Map<?, ?>) item;
                    assertThat(price.get("date")).isEqualTo("2026-06-02");
                    assertThat(price.get("adjusted_close")).isNull();
                    assertThat(price.get("status")).isEqualTo("final");
                    assertThat(price.get("data_provider")).isEqualTo("yahoo");
                })
                .anySatisfy(item -> {
                    Map<?, ?> price = (Map<?, ?>) item;
                    assertThat(price.get("date")).isEqualTo("2026-06-03");
                    assertThat(price.get("adjusted_close")).isEqualTo(8.31);
                    assertThat(price.get("status")).isEqualTo("provisional");
                });
    }

    @Test
    void returnsDataAvailabilityWhenNoPreferredListingCanBeSelectedForHistoricalFinancialInstrumentPrices() {
        OffsetDateTime now = OffsetDateTime.parse("2026-06-01T10:00:00Z");
        jdbcTemplate.update("update listing set preferred = false where id = ?", listingId);
        jdbcTemplate.update("""
                insert into venue (venue_code, name, country, timezone, calendar_code, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?)
                """, "XMIL", "Borsa Italiana", "IT", "Europe/Rome", "XMIL", now, now);
        jdbcTemplate.update("""
                insert into listing (
                  id, financial_instrument_id, venue_code, symbol, currency_code, status,
                  preferred, data_availability, data_availability_reason, universe_member,
                  sync_enabled, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.fromString("77777777-7777-7777-7777-777777777777"), instrumentId,
                "XMIL", "VWCE", "EUR", "active", false, "available", null, true, true, now, now);

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/prices?from={from}&to={to}", Map.class,
                instrumentId, "2026-06-01", "2026-06-30");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("listing_id", null);
        assertThat(response.getBody()).containsEntry("currency", null);
        assertThat(response.getBody()).containsEntry("data_availability", "unavailable");
        assertThat(response.getBody()).containsEntry("data_availability_reason", "no_preferred_listing");
        assertThat((Iterable<?>) response.getBody().get("items")).isEmpty();
    }

    @Test
    void returnsNotFoundWhenHistoricalPriceListingIsMissing() {
        UUID missingId = UUID.fromString("33333333-3333-3333-3333-333333333333");

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/listings/{id}/prices?from={from}&to={to}", Map.class,
                missingId, "2026-06-01", "2026-06-30");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        Map<?, ?> error = (Map<?, ?>) response.getBody().get("error");
        assertThat(error.get("code")).isEqualTo("listing_not_found");
    }

    @Test
    void returnsNotFoundWhenHistoricalFinancialInstrumentPriceInstrumentIsMissing() {
        UUID missingId = UUID.fromString("33333333-3333-3333-3333-333333333333");

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/prices?from={from}&to={to}", Map.class,
                missingId, "2026-06-01", "2026-06-30");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        Map<?, ?> error = (Map<?, ?>) response.getBody().get("error");
        assertThat(error.get("code")).isEqualTo("instrument_not_found");
    }

    @Test
    void rejectsIntradayHistoricalPriceSemantics() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/listings/{id}/prices?from={from}&to={to}&interval={interval}", Map.class,
                listingId, "2026-06-01", "2026-06-30", "1h");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        Map<?, ?> error = (Map<?, ?>) response.getBody().get("error");
        assertThat(error.get("code")).isEqualTo("invalid_request");
    }

    @Test
    void returnsFinancialInstrumentDividendsForDateRangeWithDataProvenance() {
        OffsetDateTime retrievedAt = OffsetDateTime.parse("2026-05-16T08:00:00Z");
        insertDividend("33333333-3333-3333-3333-333333333331", "2026-05-15", "2026-05-22", "0.43", "EUR", retrievedAt);
        insertDividend("33333333-3333-3333-3333-333333333332", "2026-06-15", null, "0.44", "EUR", retrievedAt.plusMonths(1));

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/dividends?from={from}&to={to}", Map.class,
                instrumentId, "2026-05-01", "2026-05-31");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("currency_policy", "native");
        assertThat(response.getBody()).containsEntry("data_availability", "available");
        assertThat(response.getBody()).containsEntry("data_availability_reason", null);
        assertThat((Iterable<?>) response.getBody().get("items"))
                .singleElement()
                .satisfies(item -> {
                    Map<?, ?> dividend = (Map<?, ?>) item;
                    assertThat(dividend.get("ex_date")).isEqualTo("2026-05-15");
                    assertThat(dividend.get("payment_date")).isEqualTo("2026-05-22");
                    assertThat(dividend.get("amount")).isEqualTo(0.43);
                    assertThat(dividend.get("currency")).isEqualTo("EUR");
                    assertThat(dividend.get("data_provider")).isEqualTo("yahoo");
                    assertThat(dividend.get("retrieved_at")).isEqualTo("2026-05-16T08:00:00Z");
                });
    }

    @Test
    void returnsEmptyDividendRangeForExistingFinancialInstrument() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/dividends?from={from}&to={to}", Map.class,
                instrumentId, "2026-01-01", "2026-01-31");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("data_availability", "available");
        assertThat((Iterable<?>) response.getBody().get("items")).isEmpty();
    }

    @Test
    void preservesFinancialInstrumentDataAvailabilityForDividends() {
        jdbcTemplate.update("""
                update financial_instrument
                set data_availability = ?, data_availability_reason = ?
                where id = ?
                """, "unavailable", "provider_unavailable", instrumentId);

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/dividends?from={from}&to={to}", Map.class,
                instrumentId, "2026-01-01", "2026-12-31");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("data_availability", "unavailable");
        assertThat(response.getBody()).containsEntry("data_availability_reason", "provider_unavailable");
        assertThat((Iterable<?>) response.getBody().get("items")).isEmpty();
    }

    @Test
    void returnsNotFoundWhenDividendFinancialInstrumentIsMissing() {
        UUID missingId = UUID.fromString("33333333-3333-3333-3333-333333333333");

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/dividends?from={from}&to={to}", Map.class,
                missingId, "2026-01-01", "2026-12-31");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        Map<?, ?> error = (Map<?, ?>) response.getBody().get("error");
        assertThat(error.get("code")).isEqualTo("instrument_not_found");
    }

    @Test
    void rejectsInvalidDividendDateRange() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/dividends?from={from}&to={to}", Map.class,
                instrumentId, "2026-12-31", "2026-01-01");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        Map<?, ?> error = (Map<?, ?>) response.getBody().get("error");
        assertThat(error.get("code")).isEqualTo("invalid_request");
    }

    @Test
    void returnsFinancialInstrumentCorporateActionsForDateRangeWithDataProvenance() {
        OffsetDateTime retrievedAt = OffsetDateTime.parse("2026-05-16T08:00:00Z");
        insertCorporateAction("33333333-3333-3333-3333-333333333341", "2026-05-15", "split", "2", "1",
                "Two-for-one split", retrievedAt);
        insertCorporateAction("33333333-3333-3333-3333-333333333342", "2026-06-15", "merger", null, null,
                "Merged into Acquirer S.p.A.", retrievedAt.plusMonths(1));

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/corporate-actions?from={from}&to={to}", Map.class,
                instrumentId, "2026-05-01", "2026-05-31");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("data_availability", "available");
        assertThat(response.getBody()).containsEntry("data_availability_reason", null);
        assertThat((Iterable<?>) response.getBody().get("items"))
                .singleElement()
                .satisfies(item -> {
                    Map<?, ?> corporateAction = (Map<?, ?>) item;
                    assertThat(corporateAction.get("effective_date")).isEqualTo("2026-05-15");
                    assertThat(corporateAction.get("action_type")).isEqualTo("split");
                    assertThat(corporateAction.get("ratio_numerator")).isEqualTo(2.0);
                    assertThat(corporateAction.get("ratio_denominator")).isEqualTo(1.0);
                    assertThat(corporateAction.get("target_instrument_id")).isNull();
                    assertThat(corporateAction.get("description")).isEqualTo("Two-for-one split");
                    assertThat(corporateAction.get("data_provider")).isEqualTo("yahoo");
                    assertThat(corporateAction.get("retrieved_at")).isEqualTo("2026-05-16T08:00:00Z");
                });
    }

    @Test
    void preservesFinancialInstrumentDataAvailabilityForCorporateActions() {
        jdbcTemplate.update("""
                update financial_instrument
                set data_availability = ?, data_availability_reason = ?
                where id = ?
                """, "unavailable", "provider_unavailable", instrumentId);

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/corporate-actions?from={from}&to={to}", Map.class,
                instrumentId, "2026-01-01", "2026-12-31");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("data_availability", "unavailable");
        assertThat(response.getBody()).containsEntry("data_availability_reason", "provider_unavailable");
        assertThat((Iterable<?>) response.getBody().get("items")).isEmpty();
    }

    @Test
    void rejectsCorporateActionTypesOutsideV1Scope() {
        OffsetDateTime now = OffsetDateTime.parse("2026-06-01T10:00:00Z");

        assertThatThrownBy(() -> insertCorporateAction("33333333-3333-3333-3333-333333333343", "2026-06-01",
                "spin_off", null, null, "Out of v1 scope", now))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void returnsNotFoundWhenCorporateActionFinancialInstrumentIsMissing() {
        UUID missingId = UUID.fromString("33333333-3333-3333-3333-333333333333");

        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/corporate-actions?from={from}&to={to}", Map.class,
                missingId, "2026-01-01", "2026-12-31");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        Map<?, ?> error = (Map<?, ?>) response.getBody().get("error");
        assertThat(error.get("code")).isEqualTo("instrument_not_found");
    }

    @Test
    void rejectsInvalidCorporateActionDateRange() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/instruments/{id}/corporate-actions?from={from}&to={to}", Map.class,
                instrumentId, "2026-12-31", "2026-01-01");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        Map<?, ?> error = (Map<?, ?>) response.getBody().get("error");
        assertThat(error.get("code")).isEqualTo("invalid_request");
    }

    private void insertDividend(
            String dividendId,
            String exDate,
            String paymentDate,
            String amount,
            String currency,
            OffsetDateTime retrievedAt) {
        jdbcTemplate.update("""
                insert into dividend (
                  id, financial_instrument_id, ex_date, payment_date, amount, currency_code,
                  data_provider_code, retrieved_at, created_at, updated_at
                ) values (?::uuid, ?, ?::date, ?::date, ?::numeric, ?, ?, ?, ?, ?)
                """, dividendId, instrumentId, exDate, paymentDate, amount, currency,
                "yahoo", retrievedAt, retrievedAt, retrievedAt);
    }

    private void insertCorporateAction(
            String corporateActionId,
            String actionDate,
            String type,
            String ratioNumerator,
            String ratioDenominator,
            String description,
            OffsetDateTime retrievedAt) {
        jdbcTemplate.update("""
                insert into corporate_action (
                  id, financial_instrument_id, effective_date, action_type, ratio_numerator, ratio_denominator,
                  description, data_provider_code, retrieved_at, created_at, updated_at
                ) values (?::uuid, ?, ?::date, ?, ?::numeric, ?::numeric, ?, ?, ?, ?, ?)
                """, corporateActionId, instrumentId, actionDate, type, ratioNumerator, ratioDenominator,
                description, "yahoo", retrievedAt, retrievedAt, retrievedAt);
    }

    private void insertObservedPrice(
            String priceDate,
            String status,
            String open,
            String high,
            String low,
            String close,
            String adjustedClose,
            String volume,
            OffsetDateTime retrievedAt) {
        jdbcTemplate.update("""
                insert into observed_price (
                  listing_id, price_date, open, high, low, close, adjusted_close, volume,
                  status, data_provider_code, retrieved_at, created_at, updated_at
                ) values (?, ?::date, ?::numeric, ?::numeric, ?::numeric, ?::numeric, ?::numeric, ?::numeric, ?, ?, ?, ?, ?)
                """, listingId, priceDate, open, high, low, close, adjustedClose, volume,
                status, "yahoo", retrievedAt, retrievedAt, retrievedAt);
    }

    @Test
    void returnsFinancialInstrumentDetailsByCanonicalUuid() {
        ResponseEntity<Map> response = restTemplate.getForEntity("/instruments/{id}", Map.class, instrumentId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("instrument_type", "etf");
        assertThat(response.getBody()).containsEntry("status", "active");
        assertThat(response.getBody()).containsEntry("data_availability", "available");
    }

    @Test
    void addingFinancialInstrumentToUniverseTriggersInstrumentLevelDefaultBackfillsWithoutChangingDataAvailability() {
        jdbcTemplate.update("""
                update financial_instrument
                set universe_member = false, data_availability = ?, data_availability_reason = ?
                where id = ?
                """, "unavailable", "provider_unavailable", instrumentId);

        ResponseEntity<Map> response = restTemplate.exchange(
                "/instruments/{id}/universe-membership", HttpMethod.PUT,
                new HttpEntity<>(Map.of("member", true)), Map.class, instrumentId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat(response.getBody()).containsEntry("universe_member", true);
        assertThat(response.getBody()).containsEntry("data_availability", "unavailable");
        assertThat(response.getBody()).containsEntry("data_availability_reason", "provider_unavailable");
        assertThat(response.getBody().get("maintenance_data_types"))
                .isEqualTo(java.util.List.of("metadata", "dividend", "corporate_action"));
        assertThat((Iterable<?>) response.getBody().get("backfills"))
                .hasSize(3)
                .anySatisfy(item -> assertBackfill(item, "financial_instrument", instrumentId, "metadata"))
                .anySatisfy(item -> assertBackfill(item, "financial_instrument", instrumentId, "dividend"))
                .anySatisfy(item -> assertBackfill(item, "financial_instrument", instrumentId, "corporate_action"));
    }

    @Test
    void addingListingToUniverseTriggersObservedPriceDefaultBackfill() {
        jdbcTemplate.update("update listing set universe_member = false where id = ?", listingId);

        ResponseEntity<Map> response = restTemplate.exchange(
                "/listings/{id}/universe-membership", HttpMethod.PUT,
                new HttpEntity<>(Map.of("member", true)), Map.class, listingId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("listing_id", listingId.toString());
        assertThat(response.getBody()).containsEntry("universe_member", true);
        assertThat(response.getBody().get("maintenance_data_types"))
                .isEqualTo(java.util.List.of("observed_price"));
        assertThat((Iterable<?>) response.getBody().get("backfills"))
                .singleElement()
                .satisfies(item -> assertBackfill(item, "listing", listingId, "observed_price"));
    }

    @Test
    void exposesEtfMetadataInFinancialInstrumentDetails() {
        OffsetDateTime now = OffsetDateTime.parse("2026-06-01T10:00:00Z");
        jdbcTemplate.update("""
                insert into etf_metadata (
                  financial_instrument_id, fund_manager, domicile_country, ter, replication,
                  distribution_policy, benchmark, index_provider, created_at, updated_at
                ) values (?, ?, ?, ?::numeric, ?, ?, ?, ?, ?, ?)
                """, instrumentId, "Vanguard", "IE", "0.22", "physical", "accumulating",
                "FTSE All-World", "FTSE Russell", now, now);

        ResponseEntity<Map> response = restTemplate.getForEntity("/instruments/{id}", Map.class, instrumentId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        @SuppressWarnings("unchecked")
        Map<String, Object> metadata = (Map<String, Object>) response.getBody().get("metadata");
        assertThat(metadata).containsEntry("fund_manager", "Vanguard");
        assertThat(metadata).containsEntry("domicile_country", "IE");
        assertThat(metadata).containsEntry("ter", 0.22);
        assertThat(metadata).containsEntry("replication", "physical");
        assertThat(metadata).containsEntry("distribution_policy", "accumulating");
        assertThat(metadata).containsEntry("benchmark", "FTSE All-World");
        assertThat(metadata).containsEntry("index_provider", "FTSE Russell");
    }

    @Test
    void exposesBondMetadataInFinancialInstrumentDetailsWithoutBondAnalytics() {
        UUID bondId = UUID.fromString("88888888-8888-8888-8888-888888888888");
        OffsetDateTime now = OffsetDateTime.parse("2026-06-01T10:00:00Z");
        jdbcTemplate.update("""
                insert into financial_instrument (
                  id, instrument_type, name, isin, issuer, issuer_country, status,
                  data_availability, universe_member, sync_enabled, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, bondId, "bond", "Italy 4.00% 2035", "IT0000000001", "Republic of Italy", "IT",
                "active", "available", true, true, now, now);
        jdbcTemplate.update("""
                insert into bond_metadata (
                  financial_instrument_id, maturity_date, coupon, coupon_frequency, currency_code,
                  bond_type, created_at, updated_at
                ) values (?, ?::date, ?::numeric, ?, ?, ?, ?, ?)
                """, bondId, "2035-10-30", "4.00", "annual", "EUR", "government", now, now);

        ResponseEntity<Map> response = restTemplate.getForEntity("/instruments/{id}", Map.class, bondId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("issuer", "Republic of Italy");
        @SuppressWarnings("unchecked")
        Map<String, Object> metadata = (Map<String, Object>) response.getBody().get("metadata");
        assertThat(metadata).containsEntry("maturity_date", "2035-10-30");
        assertThat(metadata).containsEntry("coupon", 4.0);
        assertThat(metadata).containsEntry("coupon_frequency", "annual");
        assertThat(metadata).containsEntry("currency", "EUR");
        assertThat(metadata).containsEntry("bond_type", "government");
        assertThat(metadata).doesNotContainKeys("accrued_interest", "yield", "duration", "clean_price", "dirty_price");
    }

    @Test
    void rejectsFinancialInstrumentTypesOutsideV1Scope() {
        OffsetDateTime now = OffsetDateTime.parse("2026-06-01T10:00:00Z");
        String[] unsupportedInstrumentTypes = { "fund", "index", "option", "future", "commodity" };

        for (int i = 0; i < unsupportedInstrumentTypes.length; i++) {
            String unsupportedInstrumentType = unsupportedInstrumentTypes[i];
            UUID unsupportedInstrumentId = UUID.fromString("99999999-9999-9999-9999-99999999999" + i);

            assertThatThrownBy(() -> jdbcTemplate.update("""
                    insert into financial_instrument (
                      id, instrument_type, name, status, data_availability,
                      universe_member, sync_enabled, created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, unsupportedInstrumentId, unsupportedInstrumentType,
                    unsupportedInstrumentType + " outside v1", "active", "available", false, true, now, now))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    private void assertBackfill(Object item, String subjectType, UUID subjectId, String dataType) {
        Map<?, ?> backfill = (Map<?, ?>) item;
        assertThat(backfill.get("subject_type")).isEqualTo(subjectType);
        assertThat(backfill.get("subject_id")).isEqualTo(subjectId.toString());
        assertThat(backfill.get("data_type")).isEqualTo(dataType);
        assertThat(backfill.get("status")).isEqualTo("pending");
        LocalDate expectedToDate = LocalDate.now(java.time.Clock.systemUTC());
        assertThat(backfill.get("from_date")).isEqualTo(expectedToDate.minusYears(5).toString());
        assertThat(backfill.get("to_date")).isEqualTo(expectedToDate.toString());
        assertThat(backfill.get("allow_partial_history")).isEqualTo(true);
    }

    @Test
    void returnsNotFoundForMissingFinancialInstrument() {
        UUID missingId = UUID.fromString("33333333-3333-3333-3333-333333333333");

        ResponseEntity<Map> response = restTemplate.getForEntity("/instruments/{id}", Map.class, missingId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        Map<?, ?> error = (Map<?, ?>) response.getBody().get("error");
        assertThat(error.get("code")).isEqualTo("instrument_not_found");
        assertThat(error.get("message")).isEqualTo("Financial Instrument not found");
    }

    @Test
    void emptySearchStillReturnsOkWithoutAConfiguredDataProvider() {
        ResponseEntity<Map> response = restTemplate.getForEntity("/instruments/search?q=does-not-exist", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((Iterable<?>) response.getBody().get("items")).isEmpty();
    }
}
