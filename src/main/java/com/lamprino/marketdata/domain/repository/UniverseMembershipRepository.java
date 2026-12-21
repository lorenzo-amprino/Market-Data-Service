package com.lamprino.marketdata.domain.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.lamprino.marketdata.domain.model.UniverseMembership;

public interface UniverseMembershipRepository {

    Optional<UniverseMembership> findFinancialInstrumentMembership(UUID instrumentId);

    Optional<UniverseMembership> findListingMembership(UUID listingId);

    /** Snapshot for price jobs. Recheck membership before starting each new window. */
    List<UUID> findEnrolledListingIds();

    boolean updateFinancialInstrumentMembership(UUID instrumentId, boolean member);

    boolean updateListingMembership(UUID listingId, boolean member);
}
