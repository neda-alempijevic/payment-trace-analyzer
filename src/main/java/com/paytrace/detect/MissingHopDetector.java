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
 * A {@code 0200} that leaves a component and never arrives, or arrives and
 * is neither forwarded nor answered. The issuer is not treated as missing
 * when the switch itself answered {@code rc=91} or {@code rc=96}.
 */
public final class MissingHopDetector implements Detector {

    @Override
    public List<Finding> detect(TransactionTrace trace, AnalysisContext context) {
        Objects.requireNonNull(trace, "trace");
        Objects.requireNonNull(context, "context");

        List<Finding> findings = new ArrayList<>();
        LogEvent dropped = RouteChecks.firstDroppedSend(trace, Mti.FINANCIAL_REQUEST);
        if (dropped != null) {
            findings.add(new Finding(
                    FindingCode.LOST_BETWEEN_HOPS,
                    Severity.ERROR,
                    dropped.component(),
                    DiagnosisTemplates.explain(FindingCode.LOST_BETWEEN_HOPS, dropped.component(), List.of(dropped)),
                    List.of(dropped)));
        }
        for (Component component : Component.values()) {
            LogEvent recv = unanswered(trace, component);
            if (recv == null) {
                continue;
            }
            findings.add(new Finding(
                    FindingCode.NO_RESPONSE_FROM_COMPONENT,
                    Severity.ERROR,
                    component,
                    DiagnosisTemplates.explain(
                            FindingCode.NO_RESPONSE_FROM_COMPONENT, component, List.of(recv)),
                    List.of(recv)));
        }
        return List.copyOf(findings);
    }

    /** The receive of {@code 0200}, when this component never sent it on or sent a {@code 0210} back. */
    private static LogEvent unanswered(TransactionTrace trace, Component component) {
        LogEvent recv = null;
        boolean seenRecv = false;
        for (LogEvent event : trace.events()) {
            if (event.component() != component) {
                continue;
            }
            if (event.direction() == Direction.RECV && event.mti() == Mti.FINANCIAL_REQUEST) {
                seenRecv = true;
                if (recv == null) {
                    recv = event;
                }
            } else if (seenRecv && event.direction() == Direction.SEND && answers(event.mti())) {
                return null;
            }
        }
        return seenRecv ? recv : null;
    }

    private static boolean answers(Mti mti) {
        return mti == Mti.FINANCIAL_REQUEST || mti == Mti.FINANCIAL_RESPONSE;
    }
}
