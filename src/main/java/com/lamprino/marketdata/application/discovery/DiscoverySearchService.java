package com.lamprino.marketdata.application.discovery;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;

import com.lamprino.marketdata.application.instrument.FinancialInstrumentCatalogService;

@Service
public class DiscoverySearchService {

    private final List<QualifiedDiscoveryProvider> providers;
    private final FinancialInstrumentCatalogService catalog;

    public DiscoverySearchService(List<QualifiedDiscoveryProvider> providers, FinancialInstrumentCatalogService catalog) {
        this.providers = providers;
        this.catalog = catalog;
    }

    public Optional<List<Result>> search(String query, int limit) {
        var items = new ArrayList<Result>();
        boolean succeeded = false;
        boolean rateLimited = false;
        for (var provider : providers) {
            if (!provider.discoveryEnabled()) {
                continue;
            }
            List<DiscoveryCandidate> candidates;
            try {
                candidates = provider.search(query, limit);
            } catch (QualifiedDiscoveryProvider.RateLimitedException throttled) {
                rateLimited = true;
                continue;
            } catch (RuntimeException upstreamFailure) {
                continue;
            }
            for (var candidate : candidates) {
                items.add(match(provider.providerCode(), candidate));
                if (items.size() == limit) {
                    return Optional.of(items);
                }
            }
            succeeded = true;
        }
        if (!succeeded && rateLimited) {
            throw new QualifiedDiscoveryProvider.RateLimitedException();
        }
        return succeeded ? Optional.of(items) : Optional.empty();
    }

    private Result match(String provider, DiscoveryCandidate candidate) {
        var matches = Stream.of(
                catalog.lookupByProviderIdentifier(provider, candidate.providerIdentifier()),
                catalog.lookupByIsin(candidate.isin()),
                catalog.lookupByVenueCodeAndSymbol(candidate.venueCode(), candidate.symbol()))
                .flatMap(Optional::stream).toList();

        UUID instrumentId = null;
        UUID listingId = null;
        for (var match : matches) {
            var instrument = match.instrument();
            if (conflicts(instrumentId, instrument.instrumentId()) || conflicts(candidate.isin(), instrument.isin())) {
                return new Result(provider, candidate, null, null);
            }
            instrumentId = instrument.instrumentId();
            var listing = match.listing();
            if (listing != null) {
                if (conflicts(listingId, listing.listingId()) || conflicts(candidate.currency(), listing.currency())
                        || conflicts(candidate.venueCode(), listing.venueCode()) || conflicts(candidate.symbol(), listing.symbol())) {
                    return new Result(provider, candidate, null, null);
                }
                listingId = listing.listingId();
            }
        }
        return new Result(provider, candidate, instrumentId, listingId);
    }

    private static <T> boolean conflicts(T left, T right) {
        return left != null && right != null && !left.equals(right);
    }

    public record Result(String provider, DiscoveryCandidate candidate, UUID knownInstrumentId, UUID knownListingId) {
    }
}
