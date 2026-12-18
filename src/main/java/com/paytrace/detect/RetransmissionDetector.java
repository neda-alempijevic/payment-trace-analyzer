package com.paytrace.detect;

import com.paytrace.diagnose.DiagnosisTemplates;
import com.paytrace.domain.Component;
import com.paytrace.domain.Direction;
import com.paytrace.domain.Finding;
import com.paytrace.domain.FindingCode;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import com.paytrace.domain.Severity;
import com.paytrace.domain.TransactionTrace;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The same component logs {@code 0200} for the same key more than once
 * in one direction. A normal receive-then-send hop is not a retransmission.
 * An identical extra copy of one line (same file and the same fields) is a
 * duplicated write, not a second transmission. One finding covers every
 * component on the transaction that repeated the request.
 */
public final class RetransmissionDetector implements Detector {

    @Override
    public List<Finding> detect(TransactionTrace trace, AnalysisContext context) {
        Objects.requireNonNull(trace, "trace");
        Objects.requireNonNull(context, "context");

        List<Component> components = new ArrayList<>();
        List<LogEvent> evidence = new ArrayList<>();
        for (Component component : Component.values()) {
            List<LogEvent> sends = distinct(trace.all(component, Direction.SEND, Mti.FINANCIAL_REQUEST));
            List<LogEvent> recvs = distinct(trace.all(component, Direction.RECV, Mti.FINANCIAL_REQUEST));
            List<LogEvent> repeated = sends.size() > 1 ? sends : recvs.size() > 1 ? recvs : List.of();
            if (repeated.size() < 2) {
                continue;
            }
            components.add(component);
            evidence.addAll(repeated);
        }
        if (evidence.isEmpty()) {
            return List.of();
        }
        Component labeled = components.size() == 1 ? components.get(0) : null;
        return List.of(new Finding(
                FindingCode.RETRANSMISSION,
                Severity.INFO,
                labeled,
                DiagnosisTemplates.explain(FindingCode.RETRANSMISSION, labeled, evidence),
                evidence));
    }

    /** Drops later copies that match an earlier line in the same file, apart from the line number. */
    private static List<LogEvent> distinct(List<LogEvent> events) {
        List<LogEvent> kept = new ArrayList<>();
        for (LogEvent event : events) {
            boolean copy = false;
            for (LogEvent earlier : kept) {
                if (sameLoggedLine(earlier, event)) {
                    copy = true;
                    break;
                }
            }
            if (!copy) {
                kept.add(event);
            }
        }
        return kept;
    }

    private static boolean sameLoggedLine(LogEvent left, LogEvent right) {
        return left.sourceFile().equals(right.sourceFile())
                && left.timestamp().equals(right.timestamp())
                && left.component() == right.component()
                && left.direction() == right.direction()
                && left.eventType().equals(right.eventType())
                && left.mti() == right.mti()
                && left.key().equals(right.key())
                && Objects.equals(left.rrn(), right.rrn())
                && Objects.equals(left.responseCode(), right.responseCode())
                && Objects.equals(left.amountMinor(), right.amountMinor())
                && Objects.equals(left.maskedPan(), right.maskedPan())
                && left.peer() == right.peer()
                && Objects.equals(left.waitedMs(), right.waitedMs());
    }
}
