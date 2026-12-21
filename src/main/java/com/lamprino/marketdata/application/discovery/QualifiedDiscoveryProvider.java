package com.lamprino.marketdata.application.discovery;

import java.util.List;

import com.lamprino.marketdata.application.ingestion.DataProviderAdapter;

/** Implement only after documenting qualification for explicit Discovery Search. */
public interface QualifiedDiscoveryProvider extends DataProviderAdapter {

    boolean discoveryEnabled();

    List<DiscoveryCandidate> search(String query, int limit);

    class RateLimitedException extends RuntimeException {
    }
}
