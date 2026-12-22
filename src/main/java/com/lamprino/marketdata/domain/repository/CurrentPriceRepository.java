package com.lamprino.marketdata.domain.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.lamprino.marketdata.domain.model.CurrentListingPrice.Listing;
import com.lamprino.marketdata.domain.model.CurrentListingPrice.Value;

public interface CurrentPriceRepository {
    Optional<Listing> findListing(UUID listingId);

    List<Listing> findListings(UUID instrumentId);

    Optional<Value> findDelayedTrade(UUID listingId, LocalDate sessionDate, Instant now);

    boolean hasDelayedTrades(UUID listingId);

    Optional<Value> findFinalClose(UUID listingId, LocalDate lastCompleted, LocalDate expectedFinal);

    Optional<String> findMaintenanceState(UUID listingId, String fact);

    void recordMaintenance(UUID listingId, String fact, boolean succeeded);
}
