package com.paytrace.detect;

import com.paytrace.correlate.HopLatency;
import com.paytrace.correlate.TraceCorrelator;
import com.paytrace.diagnose.DiagnosisTemplates;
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
import java.util.Optional;

/**
 * A component's {@link HopLatency} is over the slow-hop limit.
 * The continuation is the same one {@link TraceCorrelator#latencies} uses:
 * the request forwarded to the next hop, or the response at the end of the chain.
 */
public final class SlowHopDetector implements Detector {

    private final TraceCorrelator correlator;

    public SlowHopDetector() {
        this(new TraceCorrelator());
    }

    SlowHopDetector(TraceCorrelator correlator) {
        this.correlator = Objects.requireNonNull(correlator, "correlator");
    }

    @Override
    public List<Finding> detect(TransactionTrace trace, AnalysisContext context) {
        Objects.requireNonNull(trace, "trace");
        Objects.requireNonNull(context, "context");

        List<Finding> findings = new ArrayList<>();
        for (HopLatency hop : correlator.latencies(trace)) {
            if (hop.processing().compareTo(context.thresholds().slowHop()) <= 0) {
                continue;
            }
            LogEvent recv = trace.first(hop.component(), Direction.RECV, hop.requestMti()).orElseThrow();
            LogEvent send = continuation(trace, recv).orElseThrow();
            List<LogEvent> events = trace.events();
            List<LogEvent> evidence = List.of(recv, send, events.get(0), events.get(events.size() - 1));
            findings.add(new Finding(
                    FindingCode.SLOW_COMPONENT,
                    Severity.WARNING,
                    hop.component(),
                    DiagnosisTemplates.explain(FindingCode.SLOW_COMPONENT, hop.component(), evidence),
                    evidence));
        }
        return List.copyOf(findings);
    }

    private static Optional<LogEvent> continuation(TransactionTrace trace, LogEvent recv) {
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
}
