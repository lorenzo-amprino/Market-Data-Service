package com.lamprino.marketdata.api.discovery;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.lamprino.marketdata.application.discovery.DiscoverySearchService;
import com.lamprino.marketdata.application.discovery.QualifiedDiscoveryProvider;

@RestController
class DiscoverySearchController {

    private final DiscoverySearchService service;

    DiscoverySearchController(DiscoverySearchService service) {
        this.service = service;
    }

    @GetMapping("/instrument-discovery/search")
    ResponseEntity<?> search(@RequestParam String q, @RequestParam(defaultValue = "50") int limit) {
        if (q.isBlank() || limit < 1 || limit > 100) {
            return error(HttpStatus.BAD_REQUEST, "invalid_request", "Invalid request");
        }
        var results = service.search(q.strip(), limit);
        if (results.isPresent()) {
            return ResponseEntity.ok(Map.of("items", results.get().stream().map(Item::from).toList()));
        }
        return error(HttpStatus.SERVICE_UNAVAILABLE, "discovery_unavailable", "Discovery Search unavailable");
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    record Item(String provider, String providerIdentifier, String name, String instrumentType,
                String isin, String venueCode, String symbol, String currency, String confidence,
                boolean alreadyKnown, UUID knownInstrumentId, UUID knownListingId) {

        static Item from(DiscoverySearchService.Result result) {
            var candidate = result.candidate();
            return new Item(result.provider(), candidate.providerIdentifier(), candidate.name(),
                    candidate.instrumentType(), candidate.isin(), candidate.venueCode(), candidate.symbol(),
                    candidate.currency(), candidate.confidence(), result.knownInstrumentId() != null,
                    result.knownInstrumentId(), result.knownListingId());
        }
    }

    @ExceptionHandler(QualifiedDiscoveryProvider.RateLimitedException.class)
    ResponseEntity<?> rateLimited() {
        return error(HttpStatus.TOO_MANY_REQUESTS, "provider_rate_limited", "Discovery Search rate limited");
    }

    private ResponseEntity<?> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("error", Map.of(
                "code", code, "message", message, "details", Map.of())));
    }
}
