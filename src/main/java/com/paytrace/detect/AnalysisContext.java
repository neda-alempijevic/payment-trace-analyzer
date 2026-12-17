package com.paytrace.detect;

import com.paytrace.domain.TransactionTrace;

import java.util.List;
import java.util.Objects;

/**
 * What a detector may look at besides the trace it was given.
 * Only the duplicate rule reads {@code allTraces}.
 */
public record AnalysisContext(DetectorThresholds thresholds, List<TransactionTrace> allTraces) {

    public AnalysisContext {
        Objects.requireNonNull(thresholds, "thresholds");
        Objects.requireNonNull(allTraces, "allTraces");
        allTraces = List.copyOf(allTraces);
    }
}
