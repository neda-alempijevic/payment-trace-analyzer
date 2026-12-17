package com.paytrace.api.dto;

import com.paytrace.persistence.AnalysisSource;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AnalysisRunResponse(
        UUID runId,
        Instant createdAt,
        AnalysisSource source,
        Long seed,
        int linesParsed,
        int linesRejected,
        int totalTransactions,
        int failedTransactions,
        List<TransactionSummaryResponse> transactions) {
}
