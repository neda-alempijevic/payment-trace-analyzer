package com.paytrace.diagnose;

import com.paytrace.detect.AnalysisContext;
import com.paytrace.detect.Detector;
import com.paytrace.detect.DetectorThresholds;
import com.paytrace.detect.DuplicateSuspectDetector;
import com.paytrace.detect.MissingHopDetector;
import com.paytrace.detect.ResponseCodeDetector;
import com.paytrace.detect.RetransmissionDetector;
import com.paytrace.detect.ReversalDetector;
import com.paytrace.detect.ReversalRaceDetector;
import com.paytrace.detect.SlowHopDetector;
import com.paytrace.detect.TimeoutDetector;
import com.paytrace.domain.Finding;
import com.paytrace.domain.FindingCode;
import com.paytrace.domain.Outcome;
import com.paytrace.domain.TransactionDiagnosis;
import com.paytrace.domain.TransactionTrace;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runs every detector and keeps one root cause. The rest of the findings are
 * supporting detail. A reversal that was processed again, and a reversal that
 * was not confirmed, are inconsistent. A business decline is declined. A clean
 * trace, a slow hop, a retransmission and a suspected duplicate of an approval
 * stay approved. Everything else failed.
 */
public final class DiagnosisEngine {

    private final DetectorThresholds thresholds;
    private final List<Detector> detectors;

    public DiagnosisEngine() {
        this(DetectorThresholds.defaults());
    }

    public DiagnosisEngine(DetectorThresholds thresholds) {
        this(thresholds, List.of(
                new ReversalRaceDetector(),
                new ReversalDetector(),
                new MissingHopDetector(),
                new TimeoutDetector(),
                new ResponseCodeDetector(),
                new DuplicateSuspectDetector(),
                new RetransmissionDetector(),
                new SlowHopDetector()));
    }

    /**
     * @param detectors rules in the order findings are collected.
     *                  Equal ranks keep the earlier finding.
     */
    public DiagnosisEngine(DetectorThresholds thresholds, List<Detector> detectors) {
        this.thresholds = Objects.requireNonNull(thresholds, "thresholds");
        Objects.requireNonNull(detectors, "detectors");
        if (detectors.isEmpty()) {
            throw new IllegalArgumentException("detectors must not be empty");
        }
        for (Detector detector : detectors) {
            Objects.requireNonNull(detector, "detectors");
        }
        this.detectors = List.copyOf(detectors);
    }

    public List<TransactionDiagnosis> diagnose(List<TransactionTrace> traces) {
        Objects.requireNonNull(traces, "traces");
        List<TransactionTrace> all = List.copyOf(traces);
        AnalysisContext context = new AnalysisContext(thresholds, all);
        List<TransactionDiagnosis> diagnoses = new ArrayList<>();
        for (TransactionTrace trace : all) {
            diagnoses.add(diagnoseOne(trace, context));
        }
        return List.copyOf(diagnoses);
    }

    private TransactionDiagnosis diagnoseOne(TransactionTrace trace, AnalysisContext context) {
        List<Finding> findings = new ArrayList<>();
        for (Detector detector : detectors) {
            findings.addAll(detector.detect(trace, context));
        }
        Finding root = null;
        for (Finding finding : findings) {
            if (root == null || rank(finding.code()) < rank(root.code())) {
                root = finding;
            }
        }
        if (root == null) {
            return new TransactionDiagnosis(
                    trace.key(),
                    Outcome.APPROVED,
                    FindingCode.NONE,
                    DiagnosisTemplates.approved(trace),
                    List.of(),
                    trace.events(),
                    null);
        }
        List<Finding> supporting = new ArrayList<>();
        for (Finding finding : findings) {
            if (finding != root) {
                supporting.add(finding);
            }
        }
        return new TransactionDiagnosis(
                trace.key(),
                outcome(root.code()),
                root.code(),
                root.message(),
                supporting,
                trace.events(),
                root);
    }

    private static Outcome outcome(FindingCode root) {
        return switch (root) {
            case PROCESSED_AFTER_REVERSAL, REVERSAL_UNCONFIRMED -> Outcome.INCONSISTENT;
            case BUSINESS_DECLINE -> Outcome.DECLINED;
            case TECHNICAL_DECLINE, TIMEOUT, LATE_RESPONSE_REVERSED, LOST_BETWEEN_HOPS, NO_RESPONSE_FROM_COMPONENT ->
                    Outcome.FAILED;
            case NONE, SLOW_COMPONENT, SUSPECTED_DUPLICATE, RETRANSMISSION -> Outcome.APPROVED;
        };
    }

    /** Lower is more important. Equal ranks keep the finding that was found first. */
    private static int rank(FindingCode code) {
        return switch (code) {
            case PROCESSED_AFTER_REVERSAL -> 1;
            case REVERSAL_UNCONFIRMED -> 2;
            case LOST_BETWEEN_HOPS -> 3;
            case NO_RESPONSE_FROM_COMPONENT -> 4;
            case LATE_RESPONSE_REVERSED -> 5;
            case TIMEOUT -> 6;
            case TECHNICAL_DECLINE -> 7;
            case BUSINESS_DECLINE -> 8;
            case SUSPECTED_DUPLICATE -> 9;
            case RETRANSMISSION -> 10;
            case SLOW_COMPONENT -> 11;
            case NONE -> 12;
        };
    }
}
