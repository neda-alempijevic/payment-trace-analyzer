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

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The ATM logged {@code TIMEOUT}, or it never received a {@code 0210} within
 * the ATM wait. A {@code 0210} anywhere after that deadline is a late response.
 */
public final class TimeoutDetector implements Detector {

    @Override
    public List<Finding> detect(TransactionTrace trace, AnalysisContext context) {
        Objects.requireNonNull(trace, "trace");
        Objects.requireNonNull(context, "context");

        LogEvent atmSend = first(trace, Component.ATM_GATEWAY, Direction.SEND, Mti.FINANCIAL_REQUEST);
        LogEvent atmRecv = first(trace, Component.ATM_GATEWAY, Direction.RECV, Mti.FINANCIAL_RESPONSE);
        LogEvent timeout = trace.firstLocal(Component.ATM_GATEWAY, "TIMEOUT").orElse(null);
        Duration limit = context.thresholds().atmTimeout();

        boolean responseMissedTheWait = atmSend != null && (atmRecv == null
                || Duration.between(atmSend.timestamp(), atmRecv.timestamp()).compareTo(limit) > 0);
        if (timeout == null && !responseMissedTheWait) {
            return List.of();
        }

        Instant deadline = timeout != null
                ? timeout.timestamp()
                : atmSend.timestamp().plus(limit);
        LogEvent late = earliestAfter(trace, Mti.FINANCIAL_RESPONSE, deadline);
        FindingCode code = late == null ? FindingCode.TIMEOUT : FindingCode.LATE_RESPONSE_REVERSED;

        List<LogEvent> evidence = new ArrayList<>();
        if (atmSend != null) {
            evidence.add(atmSend);
        }
        if (late != null) {
            evidence.add(late);
        }
        if (timeout != null) {
            evidence.add(timeout);
        }
        addFirst(evidence, trace, Mti.REVERSAL_REQUEST);
        addFirst(evidence, trace, Mti.REVERSAL_RESPONSE);
        addFirst(evidence, trace, Mti.REVERSAL_ADVICE_RESPONSE);
        if (evidence.isEmpty() && atmRecv != null) {
            evidence.add(atmRecv);
        }
        // The late-response sentence is measured from the ATM's 0200. Without
        // that line there is nothing to compare, and a timeout sentence needs
        // either waitedMs or the request. Incomplete logs must not throw.
        if (code == FindingCode.LATE_RESPONSE_REVERSED && atmSend == null) {
            return List.of();
        }
        if (code == FindingCode.TIMEOUT && atmSend == null
                && (timeout == null || timeout.waitedMs() == null)) {
            return List.of();
        }
        if (evidence.isEmpty()) {
            return List.of();
        }
        return List.of(new Finding(
                code,
                Severity.ERROR,
                Component.ATM_GATEWAY,
                DiagnosisTemplates.explain(code, Component.ATM_GATEWAY, List.copyOf(evidence)),
                List.copyOf(evidence)));
    }

    private static void addFirst(List<LogEvent> evidence, TransactionTrace trace, Mti mti) {
        for (LogEvent event : trace.events()) {
            if (event.mti() == mti) {
                evidence.add(event);
                return;
            }
        }
    }

    private static LogEvent first(TransactionTrace trace, Component component, Direction direction, Mti mti) {
        return trace.first(component, direction, mti).orElse(null);
    }

    private static LogEvent earliestAfter(TransactionTrace trace, Mti mti, Instant deadline) {
        LogEvent best = null;
        for (LogEvent event : trace.events()) {
            if (event.mti() != mti || !event.timestamp().isAfter(deadline)) {
                continue;
            }
            if (best == null || event.timestamp().isBefore(best.timestamp())) {
                best = event;
            }
        }
        return best;
    }
}
