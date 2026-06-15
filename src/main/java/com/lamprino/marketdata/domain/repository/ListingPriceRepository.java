package com.lamprino.marketdata.domain.repository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import com.lamprino.marketdata.domain.model.HistoricalListingPrices;
import com.lamprino.marketdata.domain.model.LatestListingPrice;

public interface ListingPriceRepository {

    Optional<LatestListingPrice> findLatestByListingId(UUID listingId, boolean finalOnly);

    Optional<LatestListingPrice> findLatestByInstrumentId(UUID instrumentId, boolean finalOnly);

    Optional<HistoricalListingPrices> findHistoricalByListingId(UUID listingId, LocalDate from, LocalDate to);

    Optional<HistoricalListingPrices> findHistoricalByInstrumentId(UUID instrumentId, LocalDate from, LocalDate to);
}
