package com.lamprino.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockMakers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lamprino.marketdata.application.discovery.DiscoveryCandidate;
import com.lamprino.marketdata.application.discovery.QualifiedDiscoveryProvider;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class DiscoverySearchIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @Autowired
    TestRestTemplate http;

    @TestConfiguration
    static class Providers {
        @Bean
        QualifiedDiscoveryProvider first() {
            return provider("fixture");
        }

        @Bean
        QualifiedDiscoveryProvider second() {
            return provider("other");
        }

        private QualifiedDiscoveryProvider provider(String code) {
            var adapter = mock(QualifiedDiscoveryProvider.class, withSettings().mockMaker(MockMakers.PROXY));
            when(adapter.providerCode()).thenReturn(code);
            return adapter;
        }
    }

    @Autowired
    QualifiedDiscoveryProvider first;
    @Autowired
    QualifiedDiscoveryProvider second;

    @BeforeEach
    void resetProviders() {
        reset(first, second);
        when(first.providerCode()).thenReturn("fixture");
        when(second.providerCode()).thenReturn("other");
    }

    @Test
    void unavailableWithoutQualifiedEnabledProviders() {
        assertError("/instrument-discovery/search?q=VWCE", HttpStatus.SERVICE_UNAVAILABLE, "discovery_unavailable");
        verify(first, never()).search(anyString(), anyInt());
        verify(second, never()).search(anyString(), anyInt());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?q= ", "?q=x&limit=0", "?q=x&limit=101", "?q=x&limit=bad"})
    void invalidRequestsNeverReachProviders(String params) {
        when(first.discoveryEnabled()).thenReturn(true);
        assertError("/instrument-discovery/search" + params, HttpStatus.BAD_REQUEST, "invalid_request");
        verify(first, never()).search(anyString(), anyInt());
    }

    @Test
    @Sql(statements = """
            insert into financial_instrument (id, instrument_type, name, isin, status, data_availability, created_at, updated_at)
            values ('11111111-1111-1111-1111-111111111111', 'etf', 'Local', 'IE00BK5BQT80', 'active', 'available', now(), now());
            insert into venue (venue_code, name, timezone, calendar_code, created_at, updated_at)
            values ('XETR', 'Xetra', 'Europe/Berlin', 'XETR', now(), now());
            insert into listing (id, financial_instrument_id, venue_code, symbol, currency_code, status, data_availability, created_at, updated_at)
            values ('22222222-2222-2222-2222-222222222222', '11111111-1111-1111-1111-111111111111',
                    'XETR', 'VWCE', 'EUR', 'active', 'available', now(), now());
            insert into data_provider values ('fixture', 'Fixture', true, now(), now());
            insert into provider_identifier (id, provider_code, provider_identifier, listing_id, created_at, updated_at)
            values (gen_random_uuid(), 'fixture', 'mapped', '22222222-2222-2222-2222-222222222222', now(), now());
            """)
    void annotatesCandidatesWithoutPromotingOrEnrollingThem(@Autowired JdbcTemplate db) throws Exception {
        when(first.discoveryEnabled()).thenReturn(true);
        when(second.discoveryEnabled()).thenReturn(true);
        when(second.search(anyString(), anyInt())).thenThrow(new QualifiedDiscoveryProvider.RateLimitedException());
        when(first.search("VWCE", 5)).thenReturn(List.of(
                new DiscoveryCandidate(" V.DE ", " External ", "ETF", null, " xetr ", "VWCE", "eur", "HIGH"),
                new DiscoveryCandidate("V", "Fund", "etf", "ie00bk5bqt80", null, null, null, "medium"),
                new DiscoveryCandidate("mapped", "Fund", "etf", null, null, null, null, "low"),
                new DiscoveryCandidate("new", "New", "stock", null, null, "VWCE", "", "low"),
                new DiscoveryCandidate("conflict", "Other", "stock", "US0378331005", "XETR", "VWCE", "EUR", "low"),
                new DiscoveryCandidate("extra", "Extra", "stock", null, null, null, null, "low")));

        assertThat(http.getForEntity("/instruments/search?q=Local", JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(http.getForEntity("/instruments/lookup?isin=IE00BK5BQT80", JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(first, never()).search(anyString(), anyInt());
        verify(second, never()).search(anyString(), anyInt());

        var response = http.getForEntity("/instrument-discovery/search?q=VWCE&limit=5", JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var items = response.getBody().get("items");
        assertThat(items).hasSize(5);
        assertThat(items.get(0)).isEqualTo(new ObjectMapper().readTree("""
                {"provider":"fixture","provider_identifier":"V.DE","name":"External","instrument_type":"etf",
                 "isin":null,"venue_code":"XETR","symbol":"VWCE","currency":"EUR","confidence":"high",
                 "already_known":true,"known_instrument_id":"11111111-1111-1111-1111-111111111111",
                 "known_listing_id":"22222222-2222-2222-2222-222222222222"}
                """));
        assertThat(items.get(1).get("known_instrument_id")).isEqualTo(items.get(0).get("known_instrument_id"));
        assertThat(items.get(1).get("known_listing_id").isNull()).isTrue();
        assertThat(items.get(2).get("known_listing_id")).isEqualTo(items.get(0).get("known_listing_id"));
        assertThat(items.get(3).get("currency").isNull()).isTrue();
        for (int i : List.of(3, 4)) {
            assertThat(items.get(i).get("already_known").booleanValue()).isFalse();
            assertThat(items.get(i).get("known_instrument_id").isNull()).isTrue();
            assertThat(items.get(i).get("known_listing_id").isNull()).isTrue();
        }
        assertThat(db.queryForList("select universe_member from financial_instrument", Boolean.class)).containsExactly(false);
        assertThat(db.queryForList("select universe_member from listing", Boolean.class)).containsExactly(false);
    }

    @Test
    void reportsRateLimitWhenNoProviderSucceeds() {
        when(first.discoveryEnabled()).thenReturn(true);
        when(first.search("VWCE", 50)).thenThrow(new QualifiedDiscoveryProvider.RateLimitedException());
        assertError("/instrument-discovery/search?q=VWCE", HttpStatus.TOO_MANY_REQUESTS, "provider_rate_limited");
    }

    @Test
    void transientFailureOnlyPreventsResultsWhenNoProviderSucceeds() {
        when(first.discoveryEnabled()).thenReturn(true);
        when(first.search("VWCE", 50)).thenThrow(new IllegalStateException("upstream unavailable"));
        String path = "/instrument-discovery/search?q=VWCE";
        assertError(path, HttpStatus.SERVICE_UNAVAILABLE, "discovery_unavailable");

        when(second.discoveryEnabled()).thenReturn(true);
        when(second.search("VWCE", 50)).thenReturn(List.of(
                new DiscoveryCandidate("V", "Fund", "etf", null, null, null, null, "low")));
        var response = http.getForEntity(path, JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().at("/items/0/provider").asText()).isEqualTo("other");
    }

    @Test
    void emptySearchIsSuccessful() {
        when(first.discoveryEnabled()).thenReturn(true);
        when(first.search("VWCE", 50)).thenReturn(List.of());
        var response = http.getForEntity("/instrument-discovery/search?q=VWCE", JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("items").isArray()).isTrue();
        assertThat(response.getBody().get("items")).isEmpty();
        verify(first).search("VWCE", 50);
        verify(second, never()).search(anyString(), anyInt());
    }

    private void assertError(String path, HttpStatus status, String code) {
        var response = http.getForEntity(path, JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(status);
        var error = response.getBody().path("error");
        assertThat(error.path("code").asText()).isEqualTo(code);
        assertThat(error.path("message").asText()).isNotBlank();
        assertThat(error.path("details").isObject()).isTrue();
    }
}
