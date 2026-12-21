package com.lamprino.marketdata.application.price;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.lamprino.marketdata.domain.model.AdjustedListingPrices;
import com.lamprino.marketdata.domain.model.HistoricalListingPrices;
import com.lamprino.marketdata.domain.model.LatestListingPrice;
import com.lamprino.marketdata.domain.repository.ListingPriceRepository;

@Service
public class ListingPriceService {

    private final ListingPriceRepository repository;

    public ListingPriceService(ListingPriceRepository repository) {
        this.repository = repository;
    }

    public Optional<LatestListingPrice> latestPrice(UUID listingId, String status) {
        return repository.findLatestByListingId(listingId, finalOnly(status));
    }

    public Optional<LatestListingPrice> latestInstrumentPrice(UUID instrumentId, String status) {
        return repository.findLatestByInstrumentId(instrumentId, finalOnly(status));
    }

    public Optional<AdjustedListingPrices> adjustedPrices(UUID listingId, LocalDate from, LocalDate to, String interval) {
        validateHistoricalPriceRequest(from, to, interval);
        return repository.findAdjustedByListingId(listingId, from, to);
    }

    public Optional<HistoricalListingPrices> historicalPrices(UUID listingId, LocalDate from, LocalDate to, String interval) {
        validateHistoricalPriceRequest(from, to, interval);
        return repository.findHistoricalByListingId(listingId, from, to);
    }

    public Optional<HistoricalListingPrices> historicalInstrumentPrices(UUID instrumentId, LocalDate from, LocalDate to, String interval) {
        validateHistoricalPriceRequest(from, to, interval);
        return repository.findHistoricalByInstrumentId(instrumentId, from, to);
    }

    private void validateHistoricalPriceRequest(LocalDate from, LocalDate to, String interval) {
        if (from == null || to == null || from.isAfter(to) || rejectsDailyObservedPriceSemantics(interval)) {
            throw new InvalidHistoricalPriceRequestException();
        }
    }

    private boolean finalOnly(String status) {
        if (status == null || status.isBlank()) {
            return false;
        }
        if ("final".equals(status.trim())) {
            return true;
        }
        throw new InvalidLatestPriceRequestException();
    }

    private boolean rejectsDailyObservedPriceSemantics(String interval) {
        return interval != null && !interval.isBlank() && !"daily".equals(interval.trim());
    }

    public static class InvalidLatestPriceRequestException extends RuntimeException {
    }

    public static class InvalidHistoricalPriceRequestException extends RuntimeException {
    }
}
