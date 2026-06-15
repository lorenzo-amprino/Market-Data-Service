package com.lamprino.marketdata.domain.model;

import java.time.LocalDate;
import java.util.UUID;

public record BackfillRequest(
        UUID requestId,
        String subjectType,
        UUID subjectId,
        String dataType,
        LocalDate fromDate,
        LocalDate toDate,
        String status,
        boolean allowPartialHistory) {
}
