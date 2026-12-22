package com.lamprino.marketdata.application.ingestion;

import java.util.Optional;

import com.lamprino.marketdata.domain.repository.InstrumentReferenceRepository.Evidence;
import com.lamprino.marketdata.domain.repository.InstrumentReferenceRepository.Target;

/** Separate qualification from Discovery/acquisition; only for verified reference facts outside FIRDS. */
public interface QualifiedInstrumentReferenceFeed {
    String providerCode();

    /** UTC schedule based on the qualified cadence; use "-" to disable it. */
    String cron();

    /** Verify the exact identity, name and current lifecycle status with at most one upstream request. */
    Optional<Evidence> verify(Target target);
}
