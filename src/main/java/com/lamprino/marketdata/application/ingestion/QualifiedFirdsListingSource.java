package com.lamprino.marketdata.application.ingestion;

import java.util.List;

import com.lamprino.marketdata.domain.firds.FirdsCensus;
import com.lamprino.marketdata.domain.firds.FirdsListingEvidence.Lifecycle;
import com.lamprino.marketdata.domain.firds.FirdsListingEvidence.Line;
import com.lamprino.marketdata.domain.firds.FirdsListingEvidence.Primary;

/** Register only for qualified reference facts in the adapter's verified scope. */
public interface QualifiedFirdsListingSource {
    String providerCode();

    default boolean enabled() {
        return false;
    }

    /**
     * Return independently attested facts. Normalize the venue-attested line key across sources,
     * and emit lifecycle or Primary events only when their attribution and effectiveness are verified.
     * Use ProviderCalls for individual requests when a read involves multiple upstream calls.
     */
    Evidence verify(FirdsCensus.Snapshot full, FirdsCensus.Reports reports);

    record Evidence(List<Line> lines, List<Lifecycle> lifecycle, List<Primary> primary) {}
}
