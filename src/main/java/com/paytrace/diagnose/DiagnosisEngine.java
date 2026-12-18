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
import com.paytrace.domain.Component;
import com.paytrace.domain.Direction;
import com.paytrace.domain.Finding;
import com.paytrace.domain.FindingCode;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import com.paytrace.domain.Outcome;
import com.paytrace.domain.Severity;
import com.paytrace.domain.TransactionDiagnosis;
import com.paytrace.domain.TransactionTrace;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runs every detector and keeps one root cause. The rest of the findings are
 * supporting detail. A reversal that was processed again, and a reversal that
 * was not confirmed, are inconsistent. A business decline is declined. A clean
 * trace, a slow hop, a retransmission and a suspected duplicate of an approval
 * stay approved. Everything else failed.
 * <p>
 * A trace that is too incomplete to judge is {@link Outcome#UNKNOWN}, with
 * root cause {@link FindingCode#INSUFFICIENT_EVIDENCE}. A missing line is not
 * a failure. A finding is also set aside when the rest of the trace
 * contradicts it: a response or a dispense is present, a reversal response
 * was logged but its timestamp falls before the request, or a reversal with
 * no response never reached the issuer while the purchase also has no 0210.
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
        boolean atmRequested = trace.has(Component.ATM_GATEWAY, Direction.SEND, Mti.FINANCIAL_REQUEST);
        List<Finding> trusted = new ArrayList<>();
        for (Finding finding : findings) {
            if (trustworthy(finding, trace)) {
                trusted.add(finding);
            }
        }
        Finding root = null;
        for (Finding finding : trusted) {
            if (root == null || rank(finding.code()) < rank(root.code())) {
                root = finding;
            }
        }
        if (!atmRequested || (root == null && incomplete(trace))) {
            return insufficient(trace);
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
        for (Finding finding : trusted) {
            if (finding != root) {
                supporting.add(finding);
            }
        }
        if (root.code() == FindingCode.PROCESSED_AFTER_REVERSAL) {
            supporting = factOnly(supporting);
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

    /**
     * No ATM request, a single component, or a round trip that never shows
     * every hop. Approving that, or blaming a hop for it, would be a guess.
     */
    private static boolean incomplete(TransactionTrace trace) {
        return trace.components().size() == 1 || !fullyObserved(trace);
    }

    /** ATM request, each hop's forward, the issuer's answer, and the ATM's receipt. */
    private static boolean fullyObserved(TransactionTrace trace) {
        return trace.has(Component.ATM_GATEWAY, Direction.SEND, Mti.FINANCIAL_REQUEST)
                && trace.has(Component.SWITCH, Direction.RECV, Mti.FINANCIAL_REQUEST)
                && trace.has(Component.SWITCH, Direction.SEND, Mti.FINANCIAL_REQUEST)
                && trace.has(Component.PAYMENT_HOST, Direction.RECV, Mti.FINANCIAL_REQUEST)
                && trace.has(Component.PAYMENT_HOST, Direction.SEND, Mti.FINANCIAL_REQUEST)
                && trace.has(Component.ISSUER_BANK, Direction.RECV, Mti.FINANCIAL_REQUEST)
                && trace.has(Component.ISSUER_BANK, Direction.SEND, Mti.FINANCIAL_RESPONSE)
                && trace.has(Component.ATM_GATEWAY, Direction.RECV, Mti.FINANCIAL_RESPONSE);
    }

    private boolean trustworthy(Finding finding, TransactionTrace trace) {
        return switch (finding.code()) {
            case REVERSAL_UNCONFIRMED -> reversalUnconfirmedIsCredible(trace, finding);
            case LOST_BETWEEN_HOPS -> lostHopIsCredible(trace);
            case NO_RESPONSE_FROM_COMPONENT -> noResponseIsCredible(trace, finding);
            case TIMEOUT -> timeoutIsCredible(trace);
            default -> true;
        };
    }

    /**
     * A {@code 0410} inside the confirmation window still counts when it is
     * timestamped before the {@code 0400}: the clocks disagree. With no
     * response at all, an unconfirmed reversal is only credible when the
     * reversal reached the issuer, or the purchase itself was answered.
     * Otherwise the missing confirmation is the same hole as a lost request,
     * and a dropped send line must not turn that hole into a different cause.
     */
    private boolean reversalUnconfirmedIsCredible(TransactionTrace trace, Finding finding) {
        if (reversalResponseWithinWindow(trace, finding)) {
            return false;
        }
        LogEvent request = finding.evidence().get(0);
        Mti responseMti = request.mti() == null ? null : request.mti().expectedResponse().orElse(null);
        if (responseMti != null && earliest(trace, responseMti) != null) {
            return true;
        }
        if (hasFinancialResponse(trace) || request.mti() == null) {
            return true;
        }
        for (LogEvent event : trace.events()) {
            if (event.component() == Component.ISSUER_BANK && event.mti() == request.mti()) {
                return true;
            }
        }
        return false;
    }

    /**
     * A {@code 0410} logged before the {@code 0400} still pairs with it when
     * the absolute gap is inside the confirmation window. The clocks disagree;
     * the reversal was not left unanswered.
     */
    private boolean reversalResponseWithinWindow(TransactionTrace trace, Finding finding) {
        LogEvent request = finding.evidence().get(0);
        if (request.mti() == null) {
            return false;
        }
        Mti responseMti = request.mti().expectedResponse().orElse(null);
        if (responseMti == null) {
            return false;
        }
        LogEvent response = earliest(trace, responseMti);
        if (response == null) {
            return false;
        }
        Duration gap = Duration.between(request.timestamp(), response.timestamp()).abs();
        return gap.compareTo(thresholds.reversalConfirm()) <= 0;
    }

    /**
     * A send with no matching receive is a lost hop only when nothing shows
     * the message was answered. A later line from the destination does not
     * repair a missing receive.
     */
    private static boolean lostHopIsCredible(TransactionTrace trace) {
        return !dispensed(trace) && !hasFinancialResponse(trace);
    }

    /**
     * A missing forward from a hop that has a next component is ambiguous:
     * the send line may simply be absent. Only the issuer, which answers
     * instead of forwarding, is a confident dead end, and only when nobody
     * logged a {@code 0210}.
     */
    private static boolean noResponseIsCredible(TransactionTrace trace, Finding finding) {
        if (dispensed(trace) || hasFinancialResponse(trace)) {
            return false;
        }
        Component component = finding.component();
        return component == null || component.next().isEmpty();
    }

    /**
     * An explicit ATM {@code TIMEOUT} is evidence, unless a hop received the
     * {@code 0200} and never logged sending it on. That gap is a missing line
     * or a lost hop, not a timeout by itself. Inferring a timeout from a
     * missing {@code 0210} is not evidence once any response or a dispense exists.
     */
    private static boolean timeoutIsCredible(TransactionTrace trace) {
        if (dispensed(trace)) {
            return false;
        }
        if (!hasFinancialResponse(trace) && forwardMissing(trace)) {
            return false;
        }
        if (trace.firstLocal(Component.ATM_GATEWAY, "TIMEOUT").isPresent()) {
            return true;
        }
        return !hasFinancialResponse(trace);
    }

    /** A component with a next hop logged a {@code 0200} receive and no forward or answer. */
    private static boolean forwardMissing(TransactionTrace trace) {
        for (Component component : Component.values()) {
            if (component.next().isEmpty()) {
                continue;
            }
            if (trace.has(component, Direction.RECV, Mti.FINANCIAL_REQUEST)
                    && !trace.has(component, Direction.SEND, Mti.FINANCIAL_REQUEST)
                    && !trace.has(component, Direction.SEND, Mti.FINANCIAL_RESPONSE)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasFinancialResponse(TransactionTrace trace) {
        for (LogEvent event : trace.events()) {
            if (event.mti() == Mti.FINANCIAL_RESPONSE) {
                return true;
            }
        }
        return false;
    }

    private static boolean dispensed(TransactionTrace trace) {
        for (LogEvent event : trace.events()) {
            if ("DISPENSED".equals(event.eventType())) {
                return true;
            }
        }
        return false;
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

    private static TransactionDiagnosis insufficient(TransactionTrace trace) {
        Gap gap = gap(trace);
        String summary = DiagnosisTemplates.cannotJudge(trace.key(), gap.missing());
        Finding finding = new Finding(
                FindingCode.INSUFFICIENT_EVIDENCE,
                Severity.WARNING,
                gap.component(),
                summary,
                trace.events());
        return new TransactionDiagnosis(
                trace.key(),
                Outcome.UNKNOWN,
                FindingCode.INSUFFICIENT_EVIDENCE,
                summary,
                List.of(),
                trace.events(),
                finding);
    }

    private static Gap gap(TransactionTrace trace) {
        if (!trace.has(Component.ATM_GATEWAY, Direction.SEND, Mti.FINANCIAL_REQUEST)) {
            return new Gap(Component.ATM_GATEWAY, "the 0200 from the ATM gateway");
        }
        if (trace.components().size() == 1) {
            Component only = trace.components().iterator().next();
            return new Gap(only, "lines from every component except " + article(only));
        }
        if (!trace.has(Component.SWITCH, Direction.RECV, Mti.FINANCIAL_REQUEST)) {
            return new Gap(Component.SWITCH, "the switch's receipt of the 0200");
        }
        if (!trace.has(Component.SWITCH, Direction.SEND, Mti.FINANCIAL_REQUEST)) {
            return new Gap(Component.SWITCH, "the switch's forward of the 0200");
        }
        if (!trace.has(Component.PAYMENT_HOST, Direction.RECV, Mti.FINANCIAL_REQUEST)) {
            return new Gap(Component.PAYMENT_HOST, "the payment host's receipt of the 0200");
        }
        if (!trace.has(Component.PAYMENT_HOST, Direction.SEND, Mti.FINANCIAL_REQUEST)) {
            return new Gap(Component.PAYMENT_HOST, "the payment host's forward of the 0200");
        }
        if (!trace.has(Component.ISSUER_BANK, Direction.RECV, Mti.FINANCIAL_REQUEST)) {
            return new Gap(Component.ISSUER_BANK, "the issuer's receipt of the 0200");
        }
        if (!trace.has(Component.ISSUER_BANK, Direction.SEND, Mti.FINANCIAL_RESPONSE)) {
            return new Gap(Component.ISSUER_BANK, "the issuer's 0210");
        }
        if (!trace.has(Component.ATM_GATEWAY, Direction.RECV, Mti.FINANCIAL_RESPONSE)) {
            return new Gap(Component.ATM_GATEWAY, "the ATM gateway's receipt of the 0210");
        }
        return new Gap(null, "a complete route");
    }

    private static String article(Component component) {
        return switch (component) {
            case ATM_GATEWAY -> "the ATM gateway";
            case SWITCH -> "the switch";
            case PAYMENT_HOST -> "the payment host";
            case ISSUER_BANK -> "the issuer";
        };
    }

    /**
     * {@link FindingCode#PROCESSED_AFTER_REVERSAL} leaves open whether the
     * customer was debited. Supporting findings then state only their own
     * fact, so they do not contradict that open money state.
     */
    private static List<Finding> factOnly(List<Finding> supporting) {
        List<Finding> rewritten = new ArrayList<>();
        for (Finding finding : supporting) {
            String message = DiagnosisTemplates.supportingFact(finding.code(), finding.evidence());
            if (message.equals(finding.message())) {
                rewritten.add(finding);
            } else {
                rewritten.add(new Finding(
                        finding.code(),
                        finding.severity(),
                        finding.component(),
                        message,
                        finding.evidence()));
            }
        }
        return rewritten;
    }

    private static Outcome outcome(FindingCode root) {
        return switch (root) {
            case PROCESSED_AFTER_REVERSAL, REVERSAL_UNCONFIRMED -> Outcome.INCONSISTENT;
            case BUSINESS_DECLINE -> Outcome.DECLINED;
            case TECHNICAL_DECLINE, TIMEOUT, LATE_RESPONSE_REVERSED, LOST_BETWEEN_HOPS, NO_RESPONSE_FROM_COMPONENT ->
                    Outcome.FAILED;
            case NONE, SLOW_COMPONENT, SUSPECTED_DUPLICATE, RETRANSMISSION -> Outcome.APPROVED;
            case INSUFFICIENT_EVIDENCE -> Outcome.UNKNOWN;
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
            case INSUFFICIENT_EVIDENCE -> 12;
            case NONE -> 13;
        };
    }

    private record Gap(Component component, String missing) {
    }
}
