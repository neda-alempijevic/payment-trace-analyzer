package com.paytrace.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Plain-English result for one correlated transaction.
 * {@code rootCause} is {@link FindingCode#NONE} when no rule fired, and then
 * {@code rootFinding} is absent. The other rules are {@code supportingFindings}.
 * {@code timeline} is the trace in order.
 */
public record TransactionDiagnosis(
        CorrelationKey key,
        Outcome outcome,
        FindingCode rootCause,
        String summary,
        List<Finding> supportingFindings,
        List<LogEvent> timeline,
        Finding rootFinding) {

    public TransactionDiagnosis {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(rootCause, "rootCause");
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(supportingFindings, "supportingFindings");
        Objects.requireNonNull(timeline, "timeline");
        if (summary.isBlank()) {
            throw new IllegalArgumentException("summary must not be blank");
        }
        if (timeline.isEmpty()) {
            throw new IllegalArgumentException("timeline must not be empty");
        }
        if (rootCause == FindingCode.NONE) {
            if (rootFinding != null) {
                throw new IllegalArgumentException("a clean trace has no root finding");
            }
            if (!supportingFindings.isEmpty()) {
                throw new IllegalArgumentException("a clean trace has no supporting findings");
            }
        } else {
            Objects.requireNonNull(rootFinding, "rootFinding");
            if (rootFinding.code() != rootCause) {
                throw new IllegalArgumentException("root finding does not match the root cause");
            }
            if (!rootFinding.message().equals(summary)) {
                throw new IllegalArgumentException("summary must be the root finding message");
            }
        }
        supportingFindings = List.copyOf(supportingFindings);
        timeline = List.copyOf(timeline);
    }

    /** Root finding first, then the supporting ones. Empty when nothing fired. */
    public List<Finding> allFindings() {
        if (rootFinding == null) {
            return supportingFindings;
        }
        List<Finding> all = new ArrayList<>(supportingFindings.size() + 1);
        all.add(rootFinding);
        all.addAll(supportingFindings);
        return List.copyOf(all);
    }
}
