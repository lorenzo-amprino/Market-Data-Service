package com.lamprino.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
import org.springframework.test.context.bean.override.convention.TestBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.JsonNode;
import com.lamprino.marketdata.domain.repository.UniverseMembershipRepository;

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

    @TestBean
    private Clock clock;

    static Clock clock() {
        return Clock.fixed(Instant.parse("2026-06-02T18:15:00Z"), ZoneOffset.UTC);
    }

    @Autowired
    private UniverseMembershipRepository memberships;

    private final UUID instrumentId = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private final UUID listingId = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("delete from market_calendar_day");
        jdbcTemplate.update("""
                insert into market_calendar_day values
                  ('XETR', '2026-06-01', '2026-06-01 07:00Z', '2026-06-01 15:30Z', '2026-06-01 18:30Z'),
                  ('XETR', '2026-06-02', '2026-06-02 07:00Z', '2026-06-02 15:30Z', '2026-06-02 18:30Z')
                """);
        jdbcTemplate.update("delete from current_price_maintenance");
        jdbcTemplate.update("delete from delayed_trade");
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

    private Map current() {
        return restTemplate.getForObject("/listings/{id}/prices/current", Map.class, listingId);
    }

    @Test
    void currentReturnsOnlyUnadjustedFinalWhileWaitingForPublication() {
        insertObservedPrice("2026-06-01", "final", "8", "9", "7", "8.18", "8.12", "120",
                OffsetDateTime.parse("2026-06-01T18:10:00Z"));
        insertObservedPrice("2026-06-02", "provisional", "9", "10", "8", "9.50", null, "120",
                OffsetDateTime.parse("2026-06-02T15:10:00Z"));
        jdbcTemplate.update("""
                insert into adjusted_price (listing_id, price_date, open, high, low, close, volume,
                  ohlc_adjustment_basis, volume_treatment, methodology, data_provider_code, retrieved_at)
                values (?, '2026-06-02', 6, 6, 6, 6, 120, 'splits', 'unadjusted', 'Backward split adjustment',
                  'yahoo', '2026-06-02T18:10:00Z')
                """, listingId);
        Map result = current();
        assertThat(result).containsEntry("instrument_id", instrumentId.toString())
                .containsEntry("listing_id", listingId.toString()).containsEntry("venue_code", "XETR")
                .containsEntry("symbol", "VWCE").containsEntry("currency", "EUR");
        assertThat((Map) result.get("final_close")).containsEntry("price", 8.18)
                .containsEntry("session_date", "2026-06-01").containsEntry("data_provider", "yahoo")
                .containsEntry("retrieved_at", "2026-06-01T18:10:00Z").containsEntry("data_availability", "available")
                .containsEntry("data_availability_reason", null).doesNotContainKey("executed_at");
        assertThat((Map) result.get("delayed_trade")).containsEntry("price", null)
                .containsEntry("data_availability_reason", "not_maintained");
    }

    @Test
    void currentReturnsEachListingInOrderAndValidatesListingFilters() {
        UUID sameVenue = insertCurrentListing(instrumentId, "XETR", "AAA");
        jdbcTemplate.update("""
                insert into venue (venue_code, name, country, timezone, calendar_code, created_at, updated_at)
                values ('XMIL', 'Milan', 'IT', 'Europe/Rome', 'XETR', now(), now())
                """);
        UUID otherVenue = insertCurrentListing(instrumentId, "XMIL", "AAA");
        UUID otherInstrument = UUID.randomUUID();
        jdbcTemplate.update("""
                insert into financial_instrument (id, instrument_type, name, status, data_availability,
                  created_at, updated_at)
                values (?, 'etf', 'Other ETF', 'active', 'available', now(), now())
                """, otherInstrument);
        insertObservedPrice("2026-06-01", "final", "8", "9", "7", "8.18", null, "120",
                OffsetDateTime.parse("2026-06-01T18:10:00Z"));

        String path = "/instruments/{id}/prices/current";
        String filtered = path + "?listing_id={listingId}";
        Map empty = restTemplate.getForObject(path, Map.class, otherInstrument);
        assertThat(empty).containsEntry("items", List.of());
        UUID foreignListing = insertCurrentListing(otherInstrument, "XETR", "ZZZ");
        List<?> items = (List<?>) restTemplate.getForObject(path, Map.class, instrumentId).get("items");
        assertThat(items.stream().map(item -> ((Map) item).get("listing_id")).toList())
                .containsExactly(sameVenue.toString(), listingId.toString(), otherVenue.toString());
        assertThat((Map) ((Map) items.getFirst()).get("final_close")).containsEntry("price", null);
        assertThat((Map) ((Map) items.get(1)).get("final_close")).containsEntry("price", 8.18);
        assertThat(restTemplate.getForObject(filtered, Map.class, instrumentId, sameVenue))
                .containsEntry("items", List.of(items.getFirst()));
        assertThat(restTemplate.getForEntity(filtered, Map.class, instrumentId, foreignListing).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(restTemplate.getForEntity(filtered, Map.class, instrumentId, UUID.randomUUID()).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(restTemplate.getForEntity(path, Map.class, UUID.randomUUID()).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(restTemplate.getForEntity("/listings/{id}/prices/current", Map.class, UUID.randomUUID())
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    private UUID insertCurrentListing(UUID owner, String venueCode, String symbol) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                insert into listing (id, financial_instrument_id, venue_code, symbol, currency_code,
                    status, data_availability, created_at, updated_at)
                values (?, ?, ?, ?, 'EUR', 'active', 'available', now(), now())
                """, id, owner, venueCode, symbol);
        return id;
    }

    @Test
    void currentTradeUsesSessionAndExecutionOrderAndAppliesCorrectionsAndCancellations() {
        UUID otherListing = insertCurrentListing(instrumentId, "XETR", "OTHER");
        insertDelayedTrade(otherListing, "other", "2026-06-02", "2026-06-02T15:15:00Z", "12");
        insertDelayedTrade(listingId, "first", "2026-06-02", "2026-06-02T10:00:00Z", "9.50");
        insertDelayedTrade(listingId, "second", "2026-06-02", "2026-06-02T11:00:00Z", "9.75");
        jdbcTemplate.update("update delayed_trade set retrieved_at = '2026-06-02T17:00:00Z' where trade_id = 'first'");

        assertThat((Map) current().get("delayed_trade")).containsEntry("price", 9.75)
                .containsEntry("executed_at", "2026-06-02T11:00:00Z").containsEntry("session_date", "2026-06-02")
                .containsEntry("retrieved_at", "2026-06-02T16:00:00Z").containsEntry("data_provider", "yahoo")
                .containsEntry("data_availability", "available").containsEntry("data_availability_reason", null);
        assertThat((Map) current().get("final_close")).containsEntry("price", null);

        jdbcTemplate.update("update delayed_trade set price = 9.80 where trade_id = 'second'");
        assertThat((Map) current().get("delayed_trade")).containsEntry("price", 9.80);
        jdbcTemplate.update("update delayed_trade set cancelled = true where trade_id = 'second'");
        assertThat((Map) current().get("delayed_trade")).containsEntry("price", 9.50);
        jdbcTemplate.update("update delayed_trade set cancelled = true where trade_id = 'first'");
        assertThat((Map) current().get("delayed_trade")).containsEntry("price", null)
                .containsEntry("data_availability", "unavailable")
                .containsEntry("data_availability_reason", "no_trade_observed_for_session");
    }

    private void insertDelayedTrade(UUID id, String tradeId, String sessionDate, String executedAt, String price) {
        jdbcTemplate.update("""
                insert into delayed_trade (listing_id, trade_id, session_date, execution_mic, executed_at,
                  price, data_provider_code, retrieved_at)
                values (?, ?, ?::date, 'XETA', ?::timestamptz, ?::numeric, 'yahoo', '2026-06-02T16:00:00Z')
                """, id, tradeId, sessionDate, executedAt, price);
    }

    @Test
    void currentKeepsUsableFactsAfterFailureButRollsOverAtOpeningAndFinalDeadline() {
        insertDelayedTrade(listingId, "prior-trade", "2026-06-01", "2026-06-01T10:00:00Z", "8.20");
        insertObservedPrice("2026-06-01", "final", "8", "9", "7", "8.18", null, "120",
                OffsetDateTime.parse("2026-06-01T18:10:00Z"));
        jdbcTemplate.update("""
                insert into current_price_maintenance (listing_id, fact, state)
                values (?, 'delayed_trade', 'provider_unavailable'), (?, 'final_close', 'provider_unavailable')
                """, listingId, listingId);
        jdbcTemplate.update("""
                update market_calendar_day set opens_at = null, closes_at = null, final_expected_at = null
                where session_date = '2026-06-02'
                """);

        Map holiday = current();
        assertThat((Map) holiday.get("delayed_trade")).containsEntry("price", 8.20)
                .containsEntry("data_availability", "available").containsEntry("session_date", "2026-06-01");
        assertThat((Map) holiday.get("final_close")).containsEntry("price", 8.18)
                .containsEntry("data_availability", "available");

        jdbcTemplate.update("""
                update market_calendar_day set opens_at = '2026-06-02T18:15:00Z',
                  closes_at = '2026-06-02T19:00:00Z', final_expected_at = '2026-06-02T20:00:00Z'
                where session_date = '2026-06-02'
                """);
        Map opening = current();
        assertThat((Map) opening.get("delayed_trade")).containsEntry("price", null)
                .containsEntry("data_availability_reason", "provider_unavailable");
        assertThat((Map) opening.get("final_close")).containsEntry("price", 8.18);

        jdbcTemplate.update("""
                update market_calendar_day set opens_at = '2026-06-02T07:00:00Z',
                  closes_at = '2026-06-02T15:30:00Z', final_expected_at = '2026-06-02T18:15:00Z'
                where session_date = '2026-06-02'
                """);
        insertDelayedTrade(listingId, "new-trade", "2026-06-02", "2026-06-02T14:00:00Z", "8.50");
        Map overdue = current();
        assertThat((Map) overdue.get("delayed_trade")).containsEntry("price", 8.50);
        assertThat((Map) overdue.get("final_close")).containsEntry("price", null)
                .containsEntry("data_availability", "stale").containsEntry("data_availability_reason", "provider_unavailable");
        insertObservedPrice("2026-06-02", "final", "8", "9", "7", "8.60", null, "120",
                OffsetDateTime.parse("2026-06-02T18:15:00Z"));
        assertThat((Map) current().get("final_close")).containsEntry("price", 8.60)
                .containsEntry("data_availability", "available").containsEntry("session_date", "2026-06-02");

        jdbcTemplate.update("delete from market_calendar_day where session_date = '2026-06-02'");
        Map missingSchedule = current();
        assertThat((Map) missingSchedule.get("delayed_trade")).containsEntry("price", null)
                .containsEntry("data_availability_reason", "market_calendar_unavailable");
        assertThat((Map) missingSchedule.get("final_close")).containsEntry("price", null)
                .containsEntry("data_availability_reason", "market_calendar_unavailable");
    }

    @Test
    void currentDistinguishesUnmaintainedFactsFromMissingValuesForMaintainedFacts() {
        Map empty = current();
        assertThat((Map) empty.get("delayed_trade")).containsEntry("price", null)
                .containsEntry("data_availability_reason", "not_maintained");
        assertThat((Map) empty.get("final_close")).containsEntry("price", null)
                .containsEntry("data_availability_reason", "not_maintained");

        jdbcTemplate.update("""
                insert into current_price_maintenance (listing_id, fact, state)
                values (?, 'delayed_trade', 'maintained'), (?, 'final_close', 'maintained')
                """, listingId, listingId);
        Map maintained = current();
        assertThat((Map) maintained.get("delayed_trade")).containsEntry("price", null)
                .containsEntry("data_availability_reason", "no_trade_observed_for_session");
        assertThat((Map) maintained.get("final_close")).containsEntry("price", null)
                .containsEntry("data_availability_reason", "no_final_price");
    }

    @Test
    void currentRequiresTheSessionToCloseEvenWhenAFinalRowIsAlreadyStored() {
        insertObservedPrice("2026-06-01", "final", "8", "9", "7", "8.18", null, "120",
                OffsetDateTime.parse("2026-06-01T18:10:00Z"));
        insertObservedPrice("2026-06-02", "final", "9", "10", "8", "9.50", null, "120",
                OffsetDateTime.parse("2026-06-02T18:10:00Z"));
        jdbcTemplate.update("""
                update market_calendar_day set closes_at = '2026-06-02T18:20:00Z'
                where session_date = '2026-06-02'
                """);
        assertThat((Map) current().get("final_close")).containsEntry("price", 8.18);

        jdbcTemplate.update("""
                update market_calendar_day set closes_at = '2026-06-02T18:15:00Z', final_expected_at = null
                where session_date = '2026-06-02'
                """);
        assertThat((Map) current().get("final_close")).containsEntry("price", 9.50);
    }

    @Test
    void enforcesTypeAndGroupTogether() {
        String update = "update financial_instrument set instrument_type = ?, cfi_group = ?";
        for (String group : List.of("CI", "CB", "CH", "CS", "CF", "CP", "CM")) {
            assertThat(jdbcTemplate.update(update, "collective_investment_vehicle", group)).isOne();
            assertThatThrownBy(() -> jdbcTemplate.update(update, "etf", group))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
        assertThat(jdbcTemplate.update(update, "etf", "CE")).isOne();
        for (String type : List.of("stock", "bond", "collective_investment_vehicle", "unknown")) {
            assertThatThrownBy(() -> jdbcTemplate.update(update, type, "CE"))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
        assertThatThrownBy(() -> jdbcTemplate.update(update, "collective_investment_vehicle", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(update, "collective_investment_vehicle", "CX"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void catalogExposesVerifiedGroupsAndFiltersBeforeLimiting() {
        jdbcTemplate.update("""
                insert into financial_instrument (id, name, isin, instrument_type, cfi_group, status,
                    data_availability, created_at, updated_at)
                values (gen_random_uuid(), 'World Z', 'LU0052221412', 'collective_investment_vehicle', 'CM',
                        'active', 'available', now(), now()),
                       (gen_random_uuid(), 'World B', 'US0378331005', 'stock', null, 'active', 'available', now(), now()),
                       (gen_random_uuid(), 'World A', 'HK0405033157', 'etf', 'CE', 'active', 'available', now(), now())
                """);
        JsonNode all = search("q=world");
        assertThat(all.size()).isEqualTo(4);
        for (JsonNode item : all) {
            String isin = item.get("isin").asText();
            String expected = switch (isin) {
                case "HK0405033157" -> "CE";
                case "LU0052221412" -> "CM";
                default -> null;
            };
            JsonNode lookup = restTemplate.getForObject("/instruments/lookup?isin=" + isin, JsonNode.class);
            JsonNode detail = restTemplate.getForObject("/instruments/" + item.get("instrument_id").asText(), JsonNode.class);
            for (JsonNode view : List.of(item, lookup.get("instrument"), detail)) {
                assertThat(view.get("cfi_group").asText(null)).isEqualTo(expected);
            }
            if ("CM".equals(expected)) {
                assertThat(item.get("listings").isEmpty()).isTrue();
                assertThat(detail.get("metadata").isObject()).isTrue();
                assertThat(detail.get("metadata").isEmpty()).isTrue();
            }
        }
        assertThat(search("q=world&instrument_type=etf").size()).isEqualTo(2);
        assertThat(search("q=world&cfi_group=CE").size()).isOne();
        var combined = search("q=world&instrument_type=collective_investment_vehicle&cfi_group=CM&limit=1");
        assertThat(combined.size()).isOne();
        assertThat(combined.get(0).get("isin").asText()).isEqualTo("LU0052221412");
        assertThat(search("q=world&instrument_type=etf&cfi_group=CB").isEmpty()).isTrue();
        assertThat(search("q=vwce&cfi_group=CM").isEmpty()).isTrue();
        for (String invalid : List.of("cfi_group=CE", "q=w&cfi_group=ce", "q=w&cfi_group=",
                "q=w&instrument_type=ETF", "q=w&instrument_type=etf&instrument_type=etf",
                "q=w&cfi_group=CE&cfi_group=CM")) {
            assertThat(restTemplate.getForEntity("/instruments/search?" + invalid, String.class).getStatusCode())
                    .isEqualTo(HttpStatus.BAD_REQUEST);
        }
    }

    private JsonNode search(String parameters) {
        var response = restTemplate.getForEntity("/instruments/search?" + parameters, JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody().get("items");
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
        assertPrimary(listing, false);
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
        assertPrimary(listing, false);
    }

    @Test
    void returnsNotFoundWhenExactLookupDoesNotMatchALocalResource() {
        ResponseEntity<Map> response = restTemplate.getForEntity("/instruments/lookup?isin={isin}", Map.class, "missing");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        Map<?, ?> error = (Map<?, ?>) response.getBody().get("error");
        assertThat(error.get("code")).isEqualTo("instrument_not_found");
    }

    private void assertPrimary(Map<?, ?> listing, boolean expected) {
        assertThat(listing.get("primary")).isEqualTo(expected);
        assertThat(listing.containsKey("preferred")).isFalse();
    }

    @Test
    void searchesFinancialInstrumentsFromLocalDataOnly() {
        insertUnmaintainedListing();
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
                            .satisfiesExactly(first -> {
                                Map<?, ?> listing = (Map<?, ?>) first;
                                assertThat(listing.get("symbol")).isEqualTo("ABC");
                                assertPrimary(listing, false);
                            }, second -> {
                                Map<?, ?> listing = (Map<?, ?>) second;
                                assertThat(listing.get("listing_id")).isEqualTo(listingId.toString());
                                assertThat(listing.get("venue_code")).isEqualTo("XETR");
                                assertThat(listing.get("symbol")).isEqualTo("VWCE");
                                assertPrimary(listing, false);
                            });
                });
    }

    @Test
    void listsFinancialInstrumentListingsWithVenueMarketCalendarFields() {
        OffsetDateTime now = OffsetDateTime.parse("2026-06-01T10:00:00Z");
        jdbcTemplate.update("update listing set preferred = false where id = ?", listingId);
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
                """, milanListingId, instrumentId, "XMIL", "VWCE", "EUR", "suspended", true,
                "stale", "market_calendar_closed", false, true, now, now);

        ResponseEntity<Map> response = restTemplate.getForEntity("/instruments/{id}/listings", Map.class, instrumentId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("instrument_id", instrumentId.toString());
        assertThat((Iterable<?>) response.getBody().get("items"))
                .satisfiesExactly(item -> {
                    Map<?, ?> listing = (Map<?, ?>) item;
                    assertThat(listing.get("listing_id")).isEqualTo(listingId.toString());
                    assertThat(listing.get("symbol")).isEqualTo("VWCE");
                    assertThat(listing.get("currency")).isEqualTo("EUR");
                    assertThat(listing.get("status")).isEqualTo("active");
                    assertPrimary(listing, false);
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
                }, item -> {
                    Map<?, ?> listing = (Map<?, ?>) item;
                    assertPrimary(listing, false);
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
    void missingVenueCalendarCannotValidateASavedPrice() {
        insertObservedPrice("2026-06-01", "final", "8.10", "8.20", "8.05", "8.18", "8.12", "1200000",
                OffsetDateTime.parse("2026-06-01T18:10:00Z"));
        jdbcTemplate.update("update venue set calendar_code = 'UNKNOWN'");
        ResponseEntity<Map> response = restTemplate.getForEntity("/listings/{id}/prices/latest", Map.class, listingId);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("price", null).containsEntry("close", null)
                .containsEntry("data_availability", "unavailable")
                .containsEntry("data_availability_reason", "market_calendar_unavailable");
    }

    @Test
    void trimsWhitespaceFromExactVenueAndSymbolQueries() {
        var result = restTemplate.getForEntity("/instruments/lookup?venue_code={venue}&symbol={symbol}",
                Map.class, " XETR\t", "\u00A0VWCE ");
        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((Map<?, ?>) result.getBody().get("listing")).get("listing_id")).isEqualTo(listingId.toString());
    }

    @Test
    void ignoresClosedDaysAndFinalsForOpenSessionsBeforeSelectingTheLatestPrice() {
        insertObservedPrice("2026-06-01", "final", "8.10", "8.20", "8.05", "8.18", "8.12", "1200000",
                OffsetDateTime.parse("2026-06-01T18:10:00Z"));
        insertObservedPrice("2026-06-02", "final", "8.18", "8.30", "8.15", "8.25", null, "900000",
                OffsetDateTime.parse("2026-06-02T18:10:00Z"));
        jdbcTemplate.update("""
                update market_calendar_day set closes_at = '2026-06-02 18:20:00Z',
                    final_expected_at = '2026-06-02 18:25:00Z' where session_date = '2026-06-02'
                """);
        String path = "/listings/{id}/prices/latest";
        assertThat(restTemplate.getForObject(path, Map.class, listingId)).containsEntry("price", 8.18);
        assertThat(restTemplate.getForObject(path + "?status=final", Map.class, listingId)).containsEntry("price", 8.18);
        jdbcTemplate.update("""
                update market_calendar_day set opens_at = null, closes_at = null, final_expected_at = null
                where session_date = '2026-06-02'
                """);
        assertThat(restTemplate.getForObject(path, Map.class, listingId)).containsEntry("price", 8.18);
    }

    @Test
    void olderFinalExpiresAtPublicationRegardlessOfEnrollmentAndAFailedRefresh() {
        insertObservedPrice("2026-06-01", "final", "8.10", "8.20", "8.05", "8.18", "8.12", "1200000",
                OffsetDateTime.parse("2026-06-01T18:10:00Z"));
        String path = "/listings/{id}/prices/latest?status=final";
        for (boolean enrolled : new boolean[] {true, false}) {
            jdbcTemplate.update("""
                    update listing set universe_member = ?, data_availability = 'unavailable',
                        data_availability_reason = 'provider_unavailable' where id = ?
                    """, enrolled, listingId);
            jdbcTemplate.update("""
                    update market_calendar_day set final_expected_at = '2026-06-02 18:15:01Z'
                    where session_date = '2026-06-02'
                    """);
            assertThat(restTemplate.getForObject(path, Map.class, listingId))
                    .containsEntry("price", 8.18).containsEntry("data_availability", "available")
                    .containsEntry("data_availability_reason", null);
            jdbcTemplate.update("""
                    update market_calendar_day set final_expected_at = '2026-06-02 18:15:00Z'
                    where session_date = '2026-06-02'
                    """);
            assertThat(restTemplate.getForObject(path, Map.class, listingId))
                    .containsEntry("price", null).containsEntry("close", null)
                    .containsEntry("data_availability", "stale");
        }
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
    void requiresExplicitListingForSingletonSoleMaintainedAndPrimaryListings() {
        jdbcTemplate.update("update listing set preferred = false where id = ?", listingId);
        assertInstrumentPriceRoutesAbsent();

        insertUnmaintainedListing();
        assertInstrumentPriceRoutesAbsent();

        jdbcTemplate.update("update listing set preferred = true where id = ?", listingId);
        assertInstrumentPriceRoutesAbsent();
    }

    private void insertUnmaintainedListing() {
        jdbcTemplate.update("""
                insert into listing (id, financial_instrument_id, venue_code, symbol, currency_code,
                    status, data_availability, universe_member, sync_enabled, created_at, updated_at)
                values (?, ?, 'XETR', 'ABC', 'EUR', 'active', 'unavailable', false, false, now(), now())
                """, UUID.randomUUID(), instrumentId);
    }

    private void assertInstrumentPriceRoutesAbsent() {
        assertThat(restTemplate.getForEntity("/instruments/{id}/prices/latest", String.class, instrumentId)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(restTemplate.getForEntity("/instruments/{id}/prices?from=2026-06-01&to=2026-06-30",
                String.class, instrumentId).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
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
    void instrumentEnrollmentMaintainsOnlyReferenceDataAndPreservesAvailability() {
        jdbcTemplate.update("update listing set universe_member = false where id = ?", listingId);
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
                .isEqualTo(java.util.List.of("reference_data"));
        assertThat(response.getBody()).doesNotContainKey("backfills");
        assertThat(jdbcTemplate.queryForObject("select universe_member from listing where id = ?", Boolean.class, listingId))
                .isFalse();
        assertThat(jdbcTemplate.queryForObject("select count(*) from backfill_request", Integer.class)).isZero();
    }

    @Test
    void listingEnrollmentOnlyEnablesPricesForTheSelectedListing() {
        jdbcTemplate.update("update listing set universe_member = false where id = ?", listingId);
        jdbcTemplate.update("update financial_instrument set universe_member = false where id = ?", instrumentId);
        jdbcTemplate.update("""
                insert into listing (id, financial_instrument_id, venue_code, symbol, currency_code, status,
                                     data_availability, created_at, updated_at)
                values (?, ?, 'XETR', 'OTHER', 'USD', 'active', 'available', now(), now())
                """, UUID.randomUUID(), instrumentId);

        ResponseEntity<Map> response = restTemplate.exchange(
                "/listings/{id}/universe-membership", HttpMethod.PUT,
                new HttpEntity<>(Map.of("member", true)), Map.class, listingId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("listing_id", listingId.toString());
        assertThat(response.getBody()).containsEntry("universe_member", true);
        assertThat(response.getBody().get("maintenance_data_types"))
                .isEqualTo(java.util.List.of("final_daily_ohlcv", "latest_delayed_trade"));
        assertThat(response.getBody()).doesNotContainKey("backfills").containsEntry("data_availability", "available");
        assertThat(memberships.findEnrolledListingIds())
                .containsExactly(listingId);
        assertThat(jdbcTemplate.queryForObject("select universe_member from financial_instrument where id = ?",
                Boolean.class, instrumentId)).isFalse();
        assertThat(jdbcTemplate.queryForObject("select count(*) from backfill_request", Integer.class)).isZero();
    }

    @Test
    void enrollmentRequiresAnExplicitBoolean() {
        for (var body : java.util.List.of(Map.of(), Map.of("member", "false"), Map.of("member", 0))) {
            ResponseEntity<Map> response = restTemplate.exchange(
                    "/listings/{id}/universe-membership", HttpMethod.PUT,
                    new HttpEntity<>(body), Map.class, listingId);
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }
        assertThat(memberships.findEnrolledListingIds()).containsExactly(listingId);
    }

    @Test
    void unenrollmentPreservesSavedFactsAndReenrollmentIgnoresLegacyWork() {
        OffsetDateTime now = OffsetDateTime.parse("2026-06-03T18:10:00Z");
        insertObservedPrice("2026-06-01", "final", "8.10", "8.20", "8.05", "8.18", null, "1200000", now);
        insertDividend(UUID.randomUUID().toString(), "2026-06-01", "2026-06-02", "1.25", "EUR", now);
        insertCorporateAction(UUID.randomUUID().toString(), "2026-06-01", "split", "2", "1", "Split", now);
        jdbcTemplate.update("""
                insert into backfill_request (id, subject_type, subject_id, data_type, from_date, to_date,
                                              status, created_at, updated_at)
                values (gen_random_uuid(), 'listing', ?, 'observed_price', '2021-06-01', '2026-06-01', 'running', now(), now()),
                       (gen_random_uuid(), 'financial_instrument', ?, 'dividend', '2021-06-01', '2026-06-01', 'pending', now(), now())
                """, listingId, instrumentId);
        var legacy = jdbcTemplate.queryForList("select * from backfill_request order by id");

        setMembership("instruments", instrumentId, false);
        assertThat(memberships.findEnrolledListingIds()).containsExactly(listingId);
        setMembership("listings", listingId, false);
        assertThat(memberships.findEnrolledListingIds()).isEmpty();
        assertSavedFact("/listings/{id}/prices", listingId);
        assertSavedFact("/instruments/{id}/dividends", instrumentId);
        assertSavedFact("/instruments/{id}/corporate-actions", instrumentId);
        assertThat(memberships.findEnrolledListingIds()).isEmpty();
        assertThat(memberships.findFinancialInstrumentMembership(instrumentId).orElseThrow().universeMember()).isFalse();

        setMembership("listings", listingId, true);
        setMembership("listings", listingId, true);
        assertThat(memberships.findEnrolledListingIds()).containsExactly(listingId);
        setMembership("instruments", instrumentId, true);
        assertThat(jdbcTemplate.queryForList("select * from backfill_request order by id")).isEqualTo(legacy);
    }

    private void setMembership(String resource, UUID id, boolean member) {
        ResponseEntity<Map> response = restTemplate.exchange(
                "/{resource}/{id}/universe-membership", HttpMethod.PUT,
                new HttpEntity<>(Map.of("member", member)), Map.class, resource, id);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("universe_member", member).doesNotContainKey("backfills");
    }

    private void assertSavedFact(String path, UUID id) {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                path + "?from=2026-06-01&to=2026-06-03", Map.class, id);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((Iterable<?>) response.getBody().get("items")).hasSize(1);
    }

    @Test
    void referenceMetadataToleratesSevenDaysIndependentOfEnrollment() {
        jdbcTemplate.update("update financial_instrument set cfi_group = 'CE' where id = ?", instrumentId);
        jdbcTemplate.update("""
                insert into etf_metadata (financial_instrument_id, fund_manager, retrieved_at, created_at, updated_at)
                values (?, 'Manager', '2026-05-26 18:15Z', now(), now())
                """, instrumentId);
        String path = "/instruments/{id}";
        assertThat(restTemplate.getForObject(path, Map.class, instrumentId))
                .containsEntry("data_availability", "available");
        jdbcTemplate.update("update etf_metadata set retrieved_at = retrieved_at - interval '1 second'");
        for (boolean enrolled : new boolean[] {true, false}) {
            jdbcTemplate.update("update financial_instrument set universe_member = ? where id = ?", enrolled, instrumentId);
            assertThat(restTemplate.getForObject(path, Map.class, instrumentId))
                    .containsEntry("cfi_group", "CE")
                    .containsEntry("data_availability", "stale")
                    .containsEntry("data_availability_reason", "stale_metadata")
                    .containsEntry("metadata", null);
        }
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
