package com.lamprino.marketdata.domain.model;

import java.util.List;
import java.util.UUID;

public record UniverseMembership(
        String subjectType,
        UUID subjectId,
        boolean universeMember,
        String dataAvailability,
        String dataAvailabilityReason,
        List<String> maintenanceDataTypes,
        List<BackfillRequest> backfills) {
}
