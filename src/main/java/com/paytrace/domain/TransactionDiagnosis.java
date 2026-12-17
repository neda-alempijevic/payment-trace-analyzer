package com.paytrace.domain;

import java.util.List;
import java.util.Objects;

/**
 * Plain-English result for one correlated transaction.
 * {@code rootCause} is {@link FindingCode#NONE} when no rule fired.
 * The other rules are {@code supportingFindings}. {@code timeline} is the
 * trace in order.
 */
public record TransactionDiagnosis(
        CorrelationKey key,
        Outcome outcome,
        FindingCode rootCause,
        String summary,
        List<Finding> supportingFindings,
        List<LogEvent> timeline) {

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
        if (rootCause == FindingCode.NONE && !supportingFindings.isEmpty()) {
            throw new IllegalArgumentException("a clean trace has no supporting findings");
        }
        supportingFindings = List.copyOf(supportingFindings);
        timeline = List.copyOf(timeline);
    }
}
