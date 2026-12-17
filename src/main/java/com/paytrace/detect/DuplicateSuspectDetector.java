package com.paytrace.detect;

import com.paytrace.diagnose.DiagnosisTemplates;
import com.paytrace.domain.Finding;
import com.paytrace.domain.FindingCode;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import com.paytrace.domain.Severity;
import com.paytrace.domain.TransactionTrace;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Two approved transactions, different keys, same masked PAN, amount and
 * terminal, inside the duplicate window. Reported on the later trace only.
 */
public final class DuplicateSuspectDetector implements Detector {

    @Override
    public List<Finding> detect(TransactionTrace trace, AnalysisContext context) {
        Objects.requireNonNull(trace, "trace");
        Objects.requireNonNull(context, "context");

        Snapshot mine = snapshot(trace);
        if (mine == null || !"00".equals(mine.response().responseCode())) {
            return List.of();
        }

        Snapshot closestEarlier = null;
        Duration closestGap = null;
        for (TransactionTrace other : context.allTraces()) {
            if (other.key().equals(trace.key())) {
                continue;
            }
            Snapshot theirs = snapshot(other);
            if (!matches(mine, theirs)) {
                continue;
            }
            if (!isEarlier(theirs, mine)) {
                continue;
            }
            Duration gap = Duration.between(theirs.request().timestamp(), mine.request().timestamp()).abs();
            if (gap.compareTo(context.thresholds().duplicateWindow()) > 0) {
                continue;
            }
            if (closestGap == null || gap.compareTo(closestGap) < 0) {
                closestEarlier = theirs;
                closestGap = gap;
            }
        }
        if (closestEarlier == null) {
            return List.of();
        }

        List<LogEvent> evidence = List.of(
                mine.request(), closestEarlier.request(), mine.response(), closestEarlier.response());
        return List.of(new Finding(
                FindingCode.SUSPECTED_DUPLICATE,
                Severity.WARNING,
                mine.request().component(),
                DiagnosisTemplates.explain(FindingCode.SUSPECTED_DUPLICATE, mine.request().component(), evidence),
                evidence));
    }

    private static boolean matches(Snapshot mine, Snapshot other) {
        if (other == null || !"00".equals(other.response().responseCode())) {
            return false;
        }
        return mine.request().key().terminalId().equals(other.request().key().terminalId())
                && mine.request().maskedPan().equals(other.request().maskedPan())
                && mine.request().amountMinor().equals(other.request().amountMinor());
    }

    private static boolean isEarlier(Snapshot other, Snapshot mine) {
        int byTime = other.request().timestamp().compareTo(mine.request().timestamp());
        if (byTime < 0) {
            return true;
        }
        if (byTime > 0) {
            return false;
        }
        return other.request().key().toString().compareTo(mine.request().key().toString()) < 0;
    }

    private static Snapshot snapshot(TransactionTrace trace) {
        LogEvent request = null;
        for (LogEvent event : trace.events()) {
            if (event.mti() == Mti.FINANCIAL_REQUEST
                    && event.maskedPan() != null
                    && event.amountMinor() != null) {
                request = event;
                break;
            }
        }
        if (request == null) {
            return null;
        }
        LogEvent response = null;
        Instant responseAt = null;
        for (LogEvent event : trace.events()) {
            if (event.mti() != Mti.FINANCIAL_RESPONSE) {
                continue;
            }
            if (response == null || event.timestamp().isAfter(responseAt)) {
                response = event;
                responseAt = event.timestamp();
            }
        }
        if (response == null) {
            return null;
        }
        return new Snapshot(request, response);
    }

    private record Snapshot(LogEvent request, LogEvent response) {
    }
}
