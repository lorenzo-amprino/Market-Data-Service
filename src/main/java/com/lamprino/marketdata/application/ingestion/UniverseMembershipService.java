package com.lamprino.marketdata.application.ingestion;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lamprino.marketdata.domain.model.BackfillRequest;
import com.lamprino.marketdata.domain.model.UniverseMembership;
import com.lamprino.marketdata.domain.repository.UniverseMembershipRepository;

@Service
public class UniverseMembershipService {

    private static final List<String> FINANCIAL_INSTRUMENT_MAINTENANCE_DATA_TYPES = List.of(
            "metadata", "dividend", "corporate_action");
    private static final List<String> LISTING_MAINTENANCE_DATA_TYPES = List.of("observed_price");

    private final UniverseMembershipRepository repository;
    private final Clock clock;

    @Autowired
    public UniverseMembershipService(UniverseMembershipRepository repository) {
        this(repository, Clock.systemUTC());
    }

    UniverseMembershipService(UniverseMembershipRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public Optional<UniverseMembership> setFinancialInstrumentMembership(UUID instrumentId, boolean member) {
        Optional<UniverseMembership> existing = repository.findFinancialInstrumentMembership(instrumentId);
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        boolean enteredUniverse = member && !existing.get().universeMember();
        repository.updateFinancialInstrumentMembership(instrumentId, member);
        List<BackfillRequest> backfills = enteredUniverse
                ? createDefaultBackfills("financial_instrument", instrumentId, FINANCIAL_INSTRUMENT_MAINTENANCE_DATA_TYPES)
                : List.of();
        return repository.findFinancialInstrumentMembership(instrumentId)
                .map(updated -> withBackfills(updated, backfills));
    }

    @Transactional
    public Optional<UniverseMembership> setListingMembership(UUID listingId, boolean member) {
        Optional<UniverseMembership> existing = repository.findListingMembership(listingId);
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        boolean enteredUniverse = member && !existing.get().universeMember();
        repository.updateListingMembership(listingId, member);
        List<BackfillRequest> backfills = enteredUniverse
                ? createDefaultBackfills("listing", listingId, LISTING_MAINTENANCE_DATA_TYPES)
                : List.of();
        return repository.findListingMembership(listingId)
                .map(updated -> withBackfills(updated, backfills));
    }

    private List<BackfillRequest> createDefaultBackfills(String subjectType, UUID subjectId, List<String> dataTypes) {
        LocalDate toDate = LocalDate.now(clock);
        LocalDate fromDate = toDate.minusYears(5);
        return repository.createPendingBackfills(subjectType, subjectId, dataTypes, fromDate, toDate);
    }

    private UniverseMembership withBackfills(UniverseMembership membership, List<BackfillRequest> backfills) {
        return new UniverseMembership(
                membership.subjectType(),
                membership.subjectId(),
                membership.universeMember(),
                membership.dataAvailability(),
                membership.dataAvailabilityReason(),
                membership.maintenanceDataTypes(),
                backfills);
    }
}
