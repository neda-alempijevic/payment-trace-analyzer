package com.paytrace.service;

import com.paytrace.api.dto.EvidenceResponse;
import com.paytrace.api.dto.FindingResponse;
import com.paytrace.api.dto.HopLatencyResponse;
import com.paytrace.api.dto.TimelineEventResponse;
import com.paytrace.api.dto.TransactionDetailsDocument;
import com.paytrace.correlate.HopLatency;
import com.paytrace.correlate.TraceCorrelator;
import com.paytrace.domain.Direction;
import com.paytrace.domain.Finding;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.TransactionDiagnosis;
import com.paytrace.domain.TransactionTrace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns a diagnosis into the JSON document stored on a result row.
 * Card numbers are copied only from {@link LogEvent#maskedPan()}.
 */
final class TraceDetailsMapper {

    private TraceDetailsMapper() {
    }

    static TransactionDetailsDocument document(TransactionTrace trace, TransactionDiagnosis diagnosis,
                                               TraceCorrelator correlator) {
        return new TransactionDetailsDocument(timeline(trace), hops(trace, correlator), findings(diagnosis));
    }

    private static List<TimelineEventResponse> timeline(TransactionTrace trace) {
        List<TimelineEventResponse> events = new ArrayList<>();
        for (LogEvent event : trace.events()) {
            events.add(new TimelineEventResponse(
                    event.timestamp(),
                    event.component().name(),
                    event.direction().name(),
                    event.eventType(),
                    event.mti() == null ? null : event.mti().code(),
                    event.sourceFile(),
                    event.lineNumber(),
                    fields(event)));
        }
        return List.copyOf(events);
    }

    private static List<HopLatencyResponse> hops(TransactionTrace trace, TraceCorrelator correlator) {
        List<HopLatencyResponse> hops = new ArrayList<>();
        for (HopLatency hop : correlator.latencies(trace)) {
            hops.add(new HopLatencyResponse(
                    hop.component().name(),
                    hop.requestMti().code(),
                    hop.processing().toMillis()));
        }
        return List.copyOf(hops);
    }

    private static List<FindingResponse> findings(TransactionDiagnosis diagnosis) {
        List<FindingResponse> views = new ArrayList<>();
        for (Finding finding : diagnosis.allFindings()) {
            List<EvidenceResponse> evidence = new ArrayList<>();
            for (LogEvent event : finding.evidence()) {
                evidence.add(new EvidenceResponse(event.sourceFile(), event.lineNumber(), fields(event)));
            }
            views.add(new FindingResponse(
                    finding.code().name(),
                    finding.severity().name(),
                    finding.component() == null ? null : finding.component().name(),
                    finding.message(),
                    List.copyOf(evidence)));
        }
        return List.copyOf(views);
    }

    private static Map<String, String> fields(LogEvent event) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("ts", event.timestamp().toString());
        fields.put("comp", event.component().name());
        fields.put("event", event.eventType());
        if (event.mti() != null) {
            fields.put("mti", event.mti().code());
        }
        fields.put("tid", event.key().terminalId());
        fields.put("stan", event.key().stan());
        fields.put("tdt", event.key().transmissionDateTime());
        if (event.rrn() != null) {
            fields.put("rrn", event.rrn());
        }
        if (event.responseCode() != null) {
            fields.put("rc", event.responseCode());
        }
        if (event.amountMinor() != null) {
            fields.put("amount", Long.toString(event.amountMinor()));
        }
        if (event.maskedPan() != null) {
            fields.put("pan", event.maskedPan());
        }
        if (event.peer() != null && event.direction() == Direction.RECV) {
            fields.put("from", event.peer().name());
        } else if (event.peer() != null && event.direction() == Direction.SEND) {
            fields.put("to", event.peer().name());
        }
        if (event.waitedMs() != null) {
            fields.put("waitedMs", Long.toString(event.waitedMs()));
        }
        return Map.copyOf(fields);
    }
}
