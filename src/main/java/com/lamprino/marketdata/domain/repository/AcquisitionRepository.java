package com.lamprino.marketdata.domain.repository;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import com.lamprino.marketdata.domain.model.AcquisitionEvidence;

public interface AcquisitionRepository {
    UUID submit(String provider, String identifier);

    Optional<State> find(UUID id);

    Optional<Job> claim();

    void complete(Job job, AcquisitionEvidence evidence);

    void fail(Job job, String reason);

    record Job(UUID id, String provider, String identifier, boolean enabled, OffsetDateTime startedAt) {}

    record State(UUID id, String status, UUID instrumentId, UUID listingId, String failureReason,
                 OffsetDateTime createdAt, OffsetDateTime completedAt) {}

    class IdentityConflictException extends RuntimeException {}
}
