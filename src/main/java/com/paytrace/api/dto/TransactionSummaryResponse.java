package com.paytrace.api.dto;

import com.paytrace.domain.FindingCode;
import com.paytrace.domain.Outcome;
import com.paytrace.domain.Severity;

public record TransactionSummaryResponse(
        String key,
        Outcome outcome,
        FindingCode rootCause,
        Severity severity,
        String diagnosis) {
}
