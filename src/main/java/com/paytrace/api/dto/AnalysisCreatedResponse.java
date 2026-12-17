package com.paytrace.api.dto;

import java.util.UUID;

public record AnalysisCreatedResponse(
        UUID runId,
        int linesParsed,
        int linesRejected,
        int totalTransactions,
        int failedTransactions) {
}
