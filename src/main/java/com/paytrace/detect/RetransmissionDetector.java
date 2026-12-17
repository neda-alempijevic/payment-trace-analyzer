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
 */
public final class RetransmissionDetector implements Detector {

    @Override
    public List<Finding> detect(TransactionTrace trace, AnalysisContext context) {
        Objects.requireNonNull(trace, "trace");
        Objects.requireNonNull(context, "context");

        List<Finding> findings = new ArrayList<>();
        for (Component component : Component.values()) {
            List<LogEvent> sends = trace.all(component, Direction.SEND, Mti.FINANCIAL_REQUEST);
            List<LogEvent> recvs = trace.all(component, Direction.RECV, Mti.FINANCIAL_REQUEST);
            List<LogEvent> repeated = sends.size() > 1 ? sends : recvs.size() > 1 ? recvs : List.of();
            if (repeated.size() < 2) {
                continue;
            }
            findings.add(new Finding(
                    FindingCode.RETRANSMISSION,
                    Severity.INFO,
                    component,
                    DiagnosisTemplates.explain(FindingCode.RETRANSMISSION, component, repeated),
                    repeated));
        }
        return List.copyOf(findings);
    }
}
