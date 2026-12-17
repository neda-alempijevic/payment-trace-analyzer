package com.paytrace.detect;

import com.paytrace.domain.Component;
import com.paytrace.domain.CorrelationKey;
import com.paytrace.domain.Direction;
import com.paytrace.domain.Finding;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import com.paytrace.domain.TransactionTrace;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Hand-built traces for detector tests. Offsets are milliseconds from 2026-12-18T08:00:00Z. */
public final class TraceFixture {

    private static final Instant ORIGIN = Instant.parse("2026-12-18T08:00:00Z");

    private final CorrelationKey key;
    private final List<LogEvent> events = new ArrayList<>();
    private int line = 1;
    private String pan = "990000******4242";
    private long amount = 100_000L;

    public static TraceFixture of(String stan) {
        return new TraceFixture("ATM00417", stan, "1218080000");
    }

    public static TraceFixture of(String terminalId, String stan, String transmissionDateTime) {
        return new TraceFixture(terminalId, stan, transmissionDateTime);
    }

    private TraceFixture(String terminalId, String stan, String transmissionDateTime) {
        this.key = new CorrelationKey(terminalId, stan, transmissionDateTime);
    }

    public TraceFixture card(String pan, long amountMinor) {
        this.pan = pan;
        this.amount = amountMinor;
        return this;
    }

    public CorrelationKey key() {
        return key;
    }

    public TraceFixture send(long offsetMs, Component component, Mti mti, Component to) {
        return add(offsetMs, component, Direction.SEND, "SEND", mti, null, to, null);
    }

    public TraceFixture recv(long offsetMs, Component component, Mti mti, Component from) {
        return add(offsetMs, component, Direction.RECV, "RECV", mti, null, from, null);
    }

    public TraceFixture sendResponse(long offsetMs, Component component, Mti mti, String responseCode, Component to) {
        return add(offsetMs, component, Direction.SEND, "SEND", mti, responseCode, to, null);
    }

    public TraceFixture recvResponse(long offsetMs, Component component, Mti mti, String responseCode,
                                     Component from) {
        return add(offsetMs, component, Direction.RECV, "RECV", mti, responseCode, from, null);
    }

    public TraceFixture timeout(long offsetMs, long waitedMs) {
        return add(offsetMs, Component.ATM_GATEWAY, Direction.LOCAL, "TIMEOUT", null, null, null, waitedMs);
    }

    public TraceFixture dispensed(long offsetMs) {
        return add(offsetMs, Component.ATM_GATEWAY, Direction.LOCAL, "DISPENSED", null, null, null, null);
    }

    public TransactionTrace trace() {
        return new TransactionTrace(key, events);
    }

    public static AnalysisContext context(TransactionTrace... traces) {
        return new AnalysisContext(DetectorThresholds.defaults(), List.of(traces));
    }

    public static void assertEvidence(Finding finding) {
        assertFalse(finding.evidence().isEmpty(), finding::toString);
        for (LogEvent event : finding.evidence()) {
            assertFalse(event.sourceFile().isBlank());
            assertTrue(event.lineNumber() >= 1);
            assertFalse(event.evidence().isBlank());
        }
    }

    private TraceFixture add(long offsetMs, Component component, Direction direction, String eventType,
                             Mti mti, String responseCode, Component peer, Long waitedMs) {
        boolean card = "DISPENSED".equals(eventType) || (mti != null && mti.isRequest());
        events.add(new LogEvent(
                ORIGIN.plusMillis(offsetMs),
                component,
                direction,
                eventType,
                mti,
                key,
                "123456789012",
                responseCode,
                card ? amount : null,
                card ? pan : null,
                peer,
                waitedMs,
                component.name() + ".log",
                line++));
        return this;
    }
}
