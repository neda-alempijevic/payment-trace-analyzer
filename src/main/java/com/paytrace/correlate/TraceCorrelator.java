package com.paytrace.correlate;

import com.paytrace.domain.Component;
import com.paytrace.domain.CorrelationKey;
import com.paytrace.domain.Direction;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import com.paytrace.domain.TransactionTrace;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Rebuilds one timeline per cardholder transaction from the four component logs.
 * A clock offset is subtracted from that component's timestamps before ordering,
 * so a component whose clock runs fast can be pulled back into line. Offsets
 * that are not configured are zero. Event timestamps themselves stay as logged.
 */
public final class TraceCorrelator {

    /**
     * Groups events by {@link CorrelationKey}. Within a trace, events are ordered
     * by corrected time, then by chain order
     * {@code ATM_GATEWAY}, {@code SWITCH}, {@code PAYMENT_HOST}, {@code ISSUER_BANK},
     * then by source line number. Traces are ordered by the corrected time of
     * their first event.
     */
    public List<TransactionTrace> correlate(List<LogEvent> events, Map<Component, Duration> clockOffsets) {
        Objects.requireNonNull(events, "events");
        Map<Component, Duration> offsets = offsets(clockOffsets);

        Map<CorrelationKey, List<LogEvent>> grouped = new LinkedHashMap<>();
        for (LogEvent event : events) {
            Objects.requireNonNull(event, "events");
            grouped.computeIfAbsent(event.key(), key -> new ArrayList<>()).add(event);
        }

        Comparator<LogEvent> timeline = timeline(offsets);
        List<TransactionTrace> traces = new ArrayList<>();
        for (Map.Entry<CorrelationKey, List<LogEvent>> entry : grouped.entrySet()) {
            List<LogEvent> ordered = new ArrayList<>(entry.getValue());
            ordered.sort(timeline);
            traces.add(new TransactionTrace(entry.getKey(), ordered));
        }
        traces.sort(Comparator
                .comparing((TransactionTrace trace) -> corrected(trace.events().get(0), offsets))
                .thenComparing(trace -> trace.key().toString()));
        return List.copyOf(traces);
    }

    /**
     * Processing time for each component that both receives a request and sends
     * the message that continues it. A component with a next hop continues by
     * forwarding the same request. The issuer continues by sending the response.
     */
    public List<HopLatency> latencies(TransactionTrace trace) {
        Objects.requireNonNull(trace, "trace");
        List<HopLatency> latencies = new ArrayList<>();
        for (Component component : Component.values()) {
            for (Mti request : Mti.values()) {
                if (!request.isRequest()) {
                    continue;
                }
                LogEvent recv = trace.first(component, Direction.RECV, request).orElse(null);
                if (recv == null) {
                    continue;
                }
                LogEvent send = continuationAfter(trace, recv).orElse(null);
                if (send == null) {
                    continue;
                }
                latencies.add(new HopLatency(
                        component,
                        request,
                        Duration.between(recv.timestamp(), send.timestamp())));
            }
        }
        return List.copyOf(latencies);
    }

    private static Optional<LogEvent> continuationAfter(TransactionTrace trace, LogEvent recv) {
        Mti request = recv.mti();
        Mti sent = recv.component().next().isPresent()
                ? request
                : request.expectedResponse().orElse(null);
        if (sent == null) {
            return Optional.empty();
        }
        List<LogEvent> events = trace.events();
        for (int i = events.indexOf(recv) + 1; i < events.size(); i++) {
            LogEvent event = events.get(i);
            if (event.component() == recv.component()
                    && event.direction() == Direction.SEND
                    && event.mti() == sent) {
                return Optional.of(event);
            }
        }
        return Optional.empty();
    }

    private static Map<Component, Duration> offsets(Map<Component, Duration> clockOffsets) {
        Objects.requireNonNull(clockOffsets, "clockOffsets");
        for (Map.Entry<Component, Duration> entry : clockOffsets.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "clockOffsets");
            Objects.requireNonNull(entry.getValue(), "clockOffsets");
        }
        return clockOffsets;
    }

    /**
     * {@link Component} is declared in chain order, so its natural order is the
     * tie-break after corrected time. Source line number breaks what remains.
     */
    private static Comparator<LogEvent> timeline(Map<Component, Duration> offsets) {
        return Comparator
                .comparing((LogEvent event) -> corrected(event, offsets))
                .thenComparing(LogEvent::component)
                .thenComparingInt(LogEvent::lineNumber);
    }

    private static Instant corrected(LogEvent event, Map<Component, Duration> offsets) {
        return event.timestamp().minus(offsets.getOrDefault(event.component(), Duration.ZERO));
    }
}
