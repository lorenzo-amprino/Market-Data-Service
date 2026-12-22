package com.lamprino.marketdata.domain.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface InstrumentReferenceRepository {
    List<Target> findEnrolledOutsideFirds(String provider);

    void refresh(Target target, String provider, Evidence evidence, Instant retrievedAt);

    record Target(UUID instrumentId, String isin, String identifier) {}

    record Evidence(String isin, String name, String status, String reference) {
        private static final List<String> STATUSES = List.of("active", "inactive", "matured", "merged");

        public boolean verifies(Target target) {
            return target.isin().equals(isin) && name != null && !name.isBlank()
                    && status != null && STATUSES.contains(status) && reference != null && !reference.isBlank();
        }
    }
}
