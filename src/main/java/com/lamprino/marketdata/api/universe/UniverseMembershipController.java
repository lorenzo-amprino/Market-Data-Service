package com.lamprino.marketdata.api.universe;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.lamprino.marketdata.application.ingestion.UniverseMembershipService;
import com.lamprino.marketdata.domain.model.BackfillRequest;
import com.lamprino.marketdata.domain.model.UniverseMembership;

@RestController
class UniverseMembershipController {

    private final UniverseMembershipService service;

    UniverseMembershipController(UniverseMembershipService service) {
        this.service = service;
    }

    @PutMapping("/instruments/{instrumentId}/universe-membership")
    UniverseMembershipResponse setFinancialInstrumentMembership(
            @PathVariable UUID instrumentId,
            @RequestBody UniverseMembershipRequest request) {
        return service.setFinancialInstrumentMembership(instrumentId, request.member())
                .map(UniverseMembershipResponse::fromInstrument)
                .orElseThrow(InstrumentNotFoundException::new);
    }

    @PutMapping("/listings/{listingId}/universe-membership")
    UniverseMembershipResponse setListingMembership(
            @PathVariable UUID listingId,
            @RequestBody UniverseMembershipRequest request) {
        return service.setListingMembership(listingId, request.member())
                .map(UniverseMembershipResponse::fromListing)
                .orElseThrow(ListingNotFoundException::new);
    }

    record UniverseMembershipRequest(boolean member) {
    }

    record UniverseMembershipResponse(
            @JsonProperty("instrument_id") UUID instrumentId,
            @JsonProperty("listing_id") UUID listingId,
            @JsonProperty("universe_member") boolean universeMember,
            @JsonProperty("data_availability") String dataAvailability,
            @JsonProperty("data_availability_reason") String dataAvailabilityReason,
            @JsonProperty("maintenance_data_types") List<String> maintenanceDataTypes,
            List<BackfillResponse> backfills) {

        static UniverseMembershipResponse fromInstrument(UniverseMembership membership) {
            return from(membership, membership.subjectId(), null);
        }

        static UniverseMembershipResponse fromListing(UniverseMembership membership) {
            return from(membership, null, membership.subjectId());
        }

        private static UniverseMembershipResponse from(UniverseMembership membership, UUID instrumentId, UUID listingId) {
            return new UniverseMembershipResponse(
                    instrumentId,
                    listingId,
                    membership.universeMember(),
                    membership.dataAvailability(),
                    membership.dataAvailabilityReason(),
                    membership.maintenanceDataTypes(),
                    membership.backfills().stream().map(BackfillResponse::from).toList());
        }
    }

    record BackfillResponse(
            @JsonProperty("request_id") UUID requestId,
            @JsonProperty("subject_type") String subjectType,
            @JsonProperty("subject_id") UUID subjectId,
            @JsonProperty("data_type") String dataType,
            @JsonProperty("from_date") LocalDate fromDate,
            @JsonProperty("to_date") LocalDate toDate,
            String status,
            @JsonProperty("allow_partial_history") boolean allowPartialHistory) {

        static BackfillResponse from(BackfillRequest backfill) {
            return new BackfillResponse(
                    backfill.requestId(),
                    backfill.subjectType(),
                    backfill.subjectId(),
                    backfill.dataType(),
                    backfill.fromDate(),
                    backfill.toDate(),
                    backfill.status(),
                    backfill.allowPartialHistory());
        }
    }

    @ResponseStatus(HttpStatus.NOT_FOUND)
    static class InstrumentNotFoundException extends RuntimeException {
    }

    @ResponseStatus(HttpStatus.NOT_FOUND)
    static class ListingNotFoundException extends RuntimeException {
    }
}
