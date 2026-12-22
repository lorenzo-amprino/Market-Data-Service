package com.lamprino.marketdata.domain.firds;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public interface FirdsListingReconciliation {
    void reconcile(LocalDate release, Instant asOf, List<FirdsListingEvidence.Batch> evidence);

    default void reconcile(LocalDate release, Instant asOf, List<FirdsListingEvidence.Line> lines,
            List<FirdsListingEvidence.Lifecycle> lifecycle, List<FirdsListingEvidence.Primary> primary) {
        reconcile(release, asOf, List.of(new FirdsListingEvidence.Batch(lines, lifecycle, primary)));
    }
}
