package com.lamprino.marketdata.application.price;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.lamprino.marketdata.domain.model.CurrentListingPrice;
import com.lamprino.marketdata.domain.model.CurrentListingPrice.Block;
import com.lamprino.marketdata.domain.model.CurrentListingPrice.Listing;
import com.lamprino.marketdata.domain.model.MarketCalendar;
import com.lamprino.marketdata.domain.repository.CurrentPriceRepository;
import com.lamprino.marketdata.domain.repository.FinancialInstrumentCatalogRepository;
import com.lamprino.marketdata.domain.repository.MarketCalendarRepository;

@Service
public class CurrentPriceService {
    private final CurrentPriceRepository prices;
    private final FinancialInstrumentCatalogRepository instruments;
    private final MarketCalendarRepository calendars;
    private final Clock clock;

    public CurrentPriceService(CurrentPriceRepository prices, FinancialInstrumentCatalogRepository instruments,
                               MarketCalendarRepository calendars, Clock clock) {
        this.prices = prices;
        this.instruments = instruments;
        this.calendars = calendars;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<CurrentListingPrice> forListing(UUID listingId) {
        Instant now = clock.instant();
        return prices.findListing(listingId).map(listing -> evaluate(listing, now));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<CurrentListingPrice> forInstrumentListing(UUID instrumentId, UUID listingId) {
        Instant now = clock.instant();
        return prices.findListing(listingId)
                .filter(listing -> listing.instrumentId().equals(instrumentId))
                .map(listing -> evaluate(listing, now));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<List<CurrentListingPrice>> forInstrument(UUID instrumentId) {
        if (!instruments.existsById(instrumentId)) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        return Optional.of(prices.findListings(instrumentId).stream().map(listing -> evaluate(listing, now)).toList());
    }

    private CurrentListingPrice evaluate(Listing listing, Instant now) {
        MarketCalendar calendar = calendars.forListing(listing.listingId(), now);
        return new CurrentListingPrice(listing, delayedTrade(listing.listingId(), calendar, now),
                finalClose(listing.listingId(), calendar));
    }

    private Block delayedTrade(UUID listingId, MarketCalendar calendar, Instant now) {
        if (calendar.lastStarted() == null) {
            return Block.unavailable("market_calendar_unavailable");
        }
        return prices.findDelayedTrade(listingId, calendar.lastStarted(), now)
                .map(Block::available)
                .orElseGet(() -> {
                    String state = prices.findMaintenanceState(listingId, "delayed_trade")
                            .orElseGet(() -> prices.hasDelayedTrades(listingId) ? "maintained" : "not_maintained");
                    return Block.unavailable("maintained".equals(state) ? "no_trade_observed_for_session" : state);
                });
    }

    private Block finalClose(UUID listingId, MarketCalendar calendar) {
        if (calendar.lastCompleted() == null) {
            return Block.unavailable("market_calendar_unavailable");
        }
        var close = prices.findFinalClose(listingId, calendar.lastCompleted(), calendar.expectedFinal());
        if (close.isPresent() && (close.get().sessionDate().equals(calendar.lastCompleted())
                || (calendar.expectedFinal() != null && !close.get().sessionDate().isBefore(calendar.expectedFinal())))) {
            return Block.available(close.get());
        }
        if (calendar.expectedFinal() == null) {
            return Block.unavailable("market_calendar_unavailable");
        }
        String state = prices.findMaintenanceState(listingId, "final_close")
                .orElse(close.isPresent() ? "maintained" : "not_maintained");
        String reason = "maintained".equals(state) ? "no_final_price" : state;
        return close.isPresent() ? Block.stale(reason) : Block.unavailable(reason);
    }
}
