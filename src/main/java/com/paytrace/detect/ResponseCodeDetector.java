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

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The final {@code 0210}. Technical declines are {@code 91} and {@code 96}.
 * Business declines are {@code 05}, {@code 14}, {@code 51} and {@code 61}.
 */
public final class ResponseCodeDetector implements Detector {

    private static final Set<String> TECHNICAL = Set.of("91", "96");
    private static final Set<String> BUSINESS = Set.of("05", "14", "51", "61");

    @Override
    public List<Finding> detect(TransactionTrace trace, AnalysisContext context) {
        Objects.requireNonNull(trace, "trace");
        Objects.requireNonNull(context, "context");

        LogEvent response = finalResponse(trace);
        if (response == null || response.responseCode() == null) {
            return List.of();
        }
        String code = response.responseCode();
        FindingCode findingCode;
        Severity severity;
        if (TECHNICAL.contains(code)) {
            findingCode = FindingCode.TECHNICAL_DECLINE;
            severity = Severity.ERROR;
        } else if (BUSINESS.contains(code)) {
            findingCode = FindingCode.BUSINESS_DECLINE;
            severity = Severity.INFO;
        } else {
            return List.of();
        }
        return List.of(new Finding(
                findingCode,
                severity,
                response.component(),
                DiagnosisTemplates.explain(findingCode, response.component(), List.of(response)),
                List.of(response)));
    }

    /** The {@code 0210} the ATM received, or the last one logged when the ATM never saw it. */
    private static LogEvent finalResponse(TransactionTrace trace) {
        LogEvent atAtm = trace.first(Component.ATM_GATEWAY, Direction.RECV, Mti.FINANCIAL_RESPONSE)
                .orElse(null);
        if (atAtm != null) {
            return atAtm;
        }
        LogEvent last = null;
        for (LogEvent event : trace.events()) {
            if (event.mti() == Mti.FINANCIAL_RESPONSE) {
                last = event;
            }
        }
        return last;
    }
}
