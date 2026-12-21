package com.lamprino.marketdata.application.discovery;

import com.lamprino.marketdata.application.ingestion.DataProviderAdapter;
import com.lamprino.marketdata.domain.model.AcquisitionEvidence;

/** Register only for independently qualified acquisition sources. Never infer facts from search hints. */
public interface QualifiedAcquisitionProvider extends DataProviderAdapter {
    default boolean acquisitionEnabled() {
        return false;
    }

    AcquisitionEvidence verify(String providerIdentifier);
}
