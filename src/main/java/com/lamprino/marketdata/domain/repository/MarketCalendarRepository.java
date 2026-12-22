package com.lamprino.marketdata.domain.repository;

import java.time.Instant;
import java.util.UUID;

import com.lamprino.marketdata.domain.model.MarketCalendar;

public interface MarketCalendarRepository {
    MarketCalendar forListing(UUID listingId, Instant now);
}
