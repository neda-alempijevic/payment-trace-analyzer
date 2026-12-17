package com.paytrace.detect;

import com.paytrace.diagnose.DiagnosisTemplates;
import com.paytrace.domain.Finding;
import com.paytrace.domain.FindingCode;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import com.paytrace.domain.Severity;
import com.paytrace.domain.TransactionTrace;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A reversal request with no matching response inside the confirmation window.
 * <p>
 * When the original {@code 0200} and the reversal were both lost on the way,
 * this rule stays quiet. That break is {@link FindingCode#LOST_BETWEEN_HOPS};
 * calling the reversal unconfirmed would hide it, because an unconfirmed
 * reversal outranks a lost hop.
 */
public final class ReversalDetector implements Detector {

    @Override
    public List<Finding> detect(TransactionTrace trace, AnalysisContext context) {
        Objects.requireNonNull(trace, "trace");
        Objects.requireNonNull(context, "context");

        List<Finding> findings = new ArrayList<>();
        consider(trace, context, Mti.REVERSAL_REQUEST, Mti.REVERSAL_RESPONSE, findings);
        consider(trace, context, Mti.REVERSAL_ADVICE, Mti.REVERSAL_ADVICE_RESPONSE, findings);
        return List.copyOf(findings);
    }

    private static void consider(TransactionTrace trace, AnalysisContext context,
                                 Mti requestMti, Mti responseMti, List<Finding> findings) {
        LogEvent request = earliest(trace, requestMti);
        if (request == null) {
            return;
        }
        LogEvent response = earliestAtOrAfter(trace, responseMti, request);
        if (response != null) {
            Duration gap = Duration.between(request.timestamp(), response.timestamp());
            if (!gap.isNegative() && gap.compareTo(context.thresholds().reversalConfirm()) <= 0) {
                return;
            }
        } else if (bothLegsDropped(trace, requestMti)) {
            return;
        }

        List<LogEvent> evidence = response == null ? List.of(request) : List.of(request, response);
        findings.add(new Finding(
                FindingCode.REVERSAL_UNCONFIRMED,
                Severity.CRITICAL,
                request.component(),
                DiagnosisTemplates.explain(FindingCode.REVERSAL_UNCONFIRMED, request.component(), evidence),
                evidence));
    }

    private static boolean bothLegsDropped(TransactionTrace trace, Mti requestMti) {
        return RouteChecks.firstDroppedSend(trace, Mti.FINANCIAL_REQUEST) != null
                && RouteChecks.firstDroppedSend(trace, requestMti) != null;
    }

    private static LogEvent earliest(TransactionTrace trace, Mti mti) {
        LogEvent best = null;
        for (LogEvent event : trace.events()) {
            if (event.mti() != mti) {
                continue;
            }
            if (best == null || event.timestamp().isBefore(best.timestamp())) {
                best = event;
            }
        }
        return best;
    }

    private static LogEvent earliestAtOrAfter(TransactionTrace trace, Mti mti, LogEvent request) {
        LogEvent best = null;
        for (LogEvent event : trace.events()) {
            if (event.mti() != mti || event.timestamp().isBefore(request.timestamp())) {
                continue;
            }
            if (best == null || event.timestamp().isBefore(best.timestamp())) {
                best = event;
            }
        }
        return best;
    }
}
