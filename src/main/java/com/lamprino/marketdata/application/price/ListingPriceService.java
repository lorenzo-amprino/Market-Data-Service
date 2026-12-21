package com.lamprino.marketdata.application.price;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.lamprino.marketdata.domain.model.HistoricalListingPrices;
import com.lamprino.marketdata.domain.model.LatestListingPrice;
import com.lamprino.marketdata.domain.repository.ListingPriceRepository;
import com.lamprino.marketdata.domain.repository.MarketCalendarRepository;

@Service
public class ListingPriceService {

    private final ListingPriceRepository repository;
    private final MarketCalendarRepository calendars;
    private final Clock clock;

    public ListingPriceService(ListingPriceRepository repository, MarketCalendarRepository calendars, Clock clock) {
        this.repository = repository;
        this.calendars = calendars;
        this.clock = clock;
    }

    public Optional<LatestListingPrice> latestPrice(UUID listingId, String status) {
        return repository.findLatestByListingId(listingId, finalOnly(status))
                .map(price -> price.hasObservedPrice()
                        ? price.evaluate(calendars.forListing(listingId, clock.instant())) : price);
    }

    public Optional<LatestListingPrice> latestInstrumentPrice(UUID instrumentId, String status) {
        return repository.findLatestByInstrumentId(instrumentId, finalOnly(status));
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
