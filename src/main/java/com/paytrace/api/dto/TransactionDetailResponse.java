package com.paytrace.api.dto;

import com.paytrace.domain.FindingCode;
import com.paytrace.domain.Outcome;
import com.paytrace.domain.Severity;

import java.util.List;

public record TransactionDetailResponse(
        String key,
        Outcome outcome,
        FindingCode rootCause,
        Severity severity,
        String diagnosis,
        long totalLatencyMs,
        String terminalId,
        String stan,
        String rrn,
        List<TimelineEventResponse> timeline,
        List<HopLatencyResponse> hopLatencies,
        List<FindingResponse> findings) {
}
