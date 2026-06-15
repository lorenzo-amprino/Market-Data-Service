package com.lamprino.marketdata.domain.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.lamprino.marketdata.domain.model.BackfillRequest;
import com.lamprino.marketdata.domain.model.UniverseMembership;

public interface UniverseMembershipRepository {

    Optional<UniverseMembership> findFinancialInstrumentMembership(UUID instrumentId);

    Optional<UniverseMembership> findListingMembership(UUID listingId);

    boolean updateFinancialInstrumentMembership(UUID instrumentId, boolean member);

    boolean updateListingMembership(UUID listingId, boolean member);

    List<BackfillRequest> createPendingBackfills(
            String subjectType,
            UUID subjectId,
            List<String> dataTypes,
            LocalDate fromDate,
            LocalDate toDate);
}
