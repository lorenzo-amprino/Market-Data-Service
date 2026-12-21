package com.lamprino.marketdata.api.discovery;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.lamprino.marketdata.domain.repository.AcquisitionRepository;

@RestController
@RequestMapping("/instrument-discovery-requests")
class AcquisitionController {
    private final AcquisitionRepository requests;

    AcquisitionController(AcquisitionRepository requests) {
        this.requests = requests;
    }

    @PostMapping
    ResponseEntity<?> submit(@RequestBody JsonNode body) {
        String provider = body.path("provider").textValue();
        String identifier = body.path("provider_identifier").textValue();
        if (provider == null || provider.isBlank() || identifier == null || identifier.isBlank()
                || body.has("add_to_universe")) {
            return invalidRequest();
        }
        UUID id = requests.submit(provider.strip(), identifier.strip());
        return ResponseEntity.accepted().body(Map.of("request_id", id, "status", "pending"));
    }

    @GetMapping("/{id}")
    ResponseEntity<?> status(@PathVariable UUID id) {
        var state = requests.find(id);
        if (state.isEmpty()) {
            return error(HttpStatus.NOT_FOUND, "request_not_found", "Discovery request not found");
        }
        var request = state.get();
        var result = request.instrumentId() == null ? null : new Result(request.instrumentId(), request.listingId());
        return ResponseEntity.ok(new Status(request.id(), request.status(), result, request.failureReason(),
                request.createdAt(), request.completedAt()));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<?> invalidRequest() {
        return error(HttpStatus.BAD_REQUEST, "invalid_request", "Invalid request");
    }

    private ResponseEntity<?> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("error", Map.of(
                "code", code, "message", message, "details", Map.of())));
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    record Status(UUID requestId, String status, Result result, String failureReason,
                  OffsetDateTime createdAt, OffsetDateTime completedAt) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    record Result(UUID instrumentId, UUID listingId) {}
}
