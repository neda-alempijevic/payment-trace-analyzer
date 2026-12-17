package com.paytrace.api.dto;

import java.util.List;

/**
 * Timeline, hop latencies and findings stored as JSON on a result row.
 */
public record TransactionDetailsDocument(
        List<TimelineEventResponse> timeline,
        List<HopLatencyResponse> hopLatencies,
        List<FindingResponse> findings) {

    public TransactionDetailsDocument {
        timeline = timeline == null ? List.of() : List.copyOf(timeline);
        hopLatencies = hopLatencies == null ? List.of() : List.copyOf(hopLatencies);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
