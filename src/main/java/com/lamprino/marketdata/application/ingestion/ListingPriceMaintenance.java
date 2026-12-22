package com.lamprino.marketdata.application.ingestion;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.lamprino.marketdata.domain.model.ObservedListingPrice;
import com.lamprino.marketdata.domain.model.UniverseMembership;
import com.lamprino.marketdata.domain.repository.CurrentPriceRepository;
import com.lamprino.marketdata.domain.repository.ListingPriceRepository;
import com.lamprino.marketdata.domain.repository.UniverseMembershipRepository;

@Service
public class ListingPriceMaintenance {
    private static final Logger LOG = LoggerFactory.getLogger(ListingPriceMaintenance.class);

    private final UniverseMembershipRepository membership;
    private final ListingPriceRepository prices;
    private final CurrentPriceRepository current;
    private final DataProviderIngestionService ingestion;
    private final ProviderCalls calls;
    private final Clock clock;

    public ListingPriceMaintenance(UniverseMembershipRepository membership, ListingPriceRepository prices,
            CurrentPriceRepository current, DataProviderIngestionService ingestion, ProviderCalls calls, Clock clock) {
        this.membership = membership;
        this.prices = prices;
        this.current = current;
        this.ingestion = ingestion;
        this.calls = calls;
        this.clock = clock;
    }

    public void runFinal(QualifiedFinalFeed feed) {
        LOG.info("job=final_prices provider={} status=started", feed.providerCode());
        var plans = planFinal(feed);
        var attempted = new HashMap<UUID, LocalDate>();
        refreshFinal(feed, plans, attempted);
        plans.forEach((listingId, plan) -> {
            for (var window : plan.history()) {
                if (!enrolled(listingId) || Thread.currentThread().isInterrupted()) {
                    break;
                }
                // Replan before each window so publication during recovery can take priority.
                refreshFinal(feed, planFinal(feed), attempted);
                recover(feed, listingId, window, false);
            }
        });
        LOG.info("job=final_prices provider={} status=finished", feed.providerCode());
    }

    private Map<UUID, QualifiedFinalFeed.Plan> planFinal(QualifiedFinalFeed feed) {
        var plans = new LinkedHashMap<UUID, QualifiedFinalFeed.Plan>();
        var now = clock.instant();
        for (var listingId : membership.findEnrolledListingIds()) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            try {
                plans.put(listingId, feed.plan(listingId, now));
            } catch (RuntimeException failure) {
                LOG.warn("job=final_prices provider={} listing={} status=plan_failed",
                        feed.providerCode(), listingId, failure);
            }
        }
        return plans;
    }

    private void refreshFinal(QualifiedFinalFeed feed, Map<UUID, QualifiedFinalFeed.Plan> plans,
            Map<UUID, LocalDate> attempted) {
        plans.forEach((listingId, plan) -> {
            if (plan.latest() != null && !plan.latest().equals(attempted.put(listingId, plan.latest()))) {
                recover(feed, listingId, List.of(plan.latest()), true);
            }
        });
    }

    public void runDelayed(QualifiedDelayedTradeFeed feed) {
        var now = clock.instant();
        String provider = feed.providerCode();
        LOG.info("job=delayed_trade provider={} status=started", provider);
        for (var listingId : membership.findEnrolledListingIds()) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            try {
                if (enrolled(listingId) && feed.supports(listingId)) {
                    refreshDelayed(feed, listingId, now);
                }
            } catch (RuntimeException failure) {
                LOG.warn("job=delayed_trade provider={} listing={} status=refresh_failed", provider, listingId, failure);
            }
        }
        LOG.info("job=delayed_trade provider={} status=finished", provider);
    }

    private void refreshDelayed(QualifiedDelayedTradeFeed feed, UUID listingId, Instant now) {
        try {
            boolean ran = calls.request(feed.providerCode(), () -> {
                if (!enrolled(listingId)) {
                    return false;
                }
                feed.refresh(listingId, now);
                return true;
            });
            if (ran) {
                current.recordMaintenance(listingId, "delayed_trade", true);
            }
        } catch (RuntimeException failure) {
            current.recordMaintenance(listingId, "delayed_trade", false);
            throw failure;
        }
    }

    private void recover(QualifiedFinalFeed feed, UUID listingId, List<LocalDate> dates, boolean refresh) {
        if (dates.isEmpty() || !enrolled(listingId) || Thread.currentThread().isInterrupted()) {
            return;
        }
        var ordered = dates.stream().distinct().sorted().toList();
        var existing = prices.findHistoricalByListingId(listingId, ordered.getFirst(), ordered.getLast()).orElseThrow()
                .items().stream().filter(price -> "final".equals(price.status())).map(ObservedListingPrice::date)
                .collect(Collectors.toSet());
        var missing = ordered.stream().filter(date -> !existing.contains(date)).toList();
        if (missing.isEmpty()) {
            return;
        }
        String provider = feed.providerCode();
        try {
            List<NormalizedObservedPrice> fetched = calls.request(provider,
                    () -> enrolled(listingId) ? Objects.requireNonNull(feed.fetch(listingId, missing)) : null);
            if (fetched != null) {
                ingestion.saveFinalWindow(listingId, provider, missing, fetched);
                if (refresh) {
                    current.recordMaintenance(listingId, "final_close", true);
                }
            }
        } catch (RuntimeException failure) {
            if (refresh) {
                current.recordMaintenance(listingId, "final_close", false);
            }
            LOG.warn("job=final_prices provider={} listing={} from={} to={} status=window_failed",
                    provider, listingId, missing.getFirst(), missing.getLast(), failure);
        }
    }

    private boolean enrolled(UUID listingId) {
        return membership.findListingMembership(listingId).map(UniverseMembership::universeMember).orElse(false);
    }
}
