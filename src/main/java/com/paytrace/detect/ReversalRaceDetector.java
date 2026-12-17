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

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A {@code 0200} is processed on a component after a {@code 0400} for the
 * same key already passed that component.
 */
public final class ReversalRaceDetector implements Detector {

    @Override
    public List<Finding> detect(TransactionTrace trace, AnalysisContext context) {
        Objects.requireNonNull(trace, "trace");
        Objects.requireNonNull(context, "context");

        Map<Component, Race> races = new EnumMap<>(Component.class);
        for (Component component : Component.values()) {
            Race race = raceOn(trace, component);
            if (race != null) {
                races.put(component, race);
            }
        }
        if (races.isEmpty()) {
            return List.of();
        }

        Component chosen = choose(trace, races);
        Race race = races.get(chosen);
        LogEvent approval = approvalAfter(trace, race.reversal());
        List<LogEvent> evidence = approval == null
                ? List.of(race.reversal(), race.request())
                : List.of(race.reversal(), race.request(), approval);
        return List.of(new Finding(
                FindingCode.PROCESSED_AFTER_REVERSAL,
                Severity.CRITICAL,
                chosen,
                DiagnosisTemplates.explain(FindingCode.PROCESSED_AFTER_REVERSAL, chosen, evidence),
                evidence));
    }

    /**
     * Prefer the furthest component that both raced and was followed by an
     * approval, so the sentence names the hop that accepted the retransmission.
     */
    private static Component choose(TransactionTrace trace, Map<Component, Race> races) {
        Component withApproval = null;
        Component first = null;
        for (Component component : Component.values()) {
            Race race = races.get(component);
            if (race == null) {
                continue;
            }
            if (first == null) {
                first = component;
            }
            if (approvalAfter(trace, race.reversal()) != null) {
                withApproval = component;
            }
        }
        return withApproval != null ? withApproval : first;
    }

    private static Race raceOn(TransactionTrace trace, Component component) {
        LogEvent reversal = earliest(trace, component, Mti.REVERSAL_REQUEST, null);
        if (reversal == null) {
            return null;
        }
        LogEvent request = earliest(trace, component, Mti.FINANCIAL_REQUEST, reversal);
        if (request == null) {
            return null;
        }
        return new Race(reversal, request);
    }

    /** Earliest processed event of {@code mti} on {@code component}, optionally strictly after {@code after}. */
    private static LogEvent earliest(TransactionTrace trace, Component component, Mti mti, LogEvent after) {
        List<LogEvent> events = trace.events();
        LogEvent best = null;
        for (LogEvent event : events) {
            if (event.component() != component || event.mti() != mti || !processed(event)) {
                continue;
            }
            if (after != null && !isAfter(events, after, event)) {
                continue;
            }
            if (best == null || isAfter(events, event, best)) {
                best = event;
            }
        }
        return best;
    }

    private static boolean processed(LogEvent event) {
        return event.direction() == Direction.RECV || event.direction() == Direction.SEND;
    }

    /** {@code later} follows {@code earlier} in time, or at the same time further down the trace. */
    private static boolean isAfter(List<LogEvent> events, LogEvent earlier, LogEvent later) {
        int byTime = later.timestamp().compareTo(earlier.timestamp());
        if (byTime > 0) {
            return true;
        }
        if (byTime < 0) {
            return false;
        }
        return events.indexOf(later) > events.indexOf(earlier);
    }

    private static LogEvent approvalAfter(TransactionTrace trace, LogEvent reversal) {
        List<LogEvent> events = trace.events();
        LogEvent best = null;
        for (LogEvent event : events) {
            if (event.mti() != Mti.FINANCIAL_RESPONSE || !"00".equals(event.responseCode())) {
                continue;
            }
            if (!isAfter(events, reversal, event)) {
                continue;
            }
            if (best == null || isAfter(events, event, best)) {
                best = event;
            }
        }
        return best;
    }

    private record Race(LogEvent reversal, LogEvent request) {
    }
}
