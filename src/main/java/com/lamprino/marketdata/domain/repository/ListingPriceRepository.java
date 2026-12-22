package com.lamprino.marketdata.domain.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import com.lamprino.marketdata.domain.model.AdjustedListingPrices;
import com.lamprino.marketdata.domain.model.HistoricalListingPrices;
import com.lamprino.marketdata.domain.model.LatestListingPrice;
import com.lamprino.marketdata.domain.model.MarketCalendar;

public interface ListingPriceRepository {

    Optional<AdjustedListingPrices> findAdjustedByListingId(UUID listingId, LocalDate from, LocalDate to);

    Optional<LatestListingPrice> findLatestByListingId(
            UUID listingId, boolean finalOnly, MarketCalendar calendar, Instant now);

    Optional<HistoricalListingPrices> findHistoricalByListingId(UUID listingId, LocalDate from, LocalDate to);
}
