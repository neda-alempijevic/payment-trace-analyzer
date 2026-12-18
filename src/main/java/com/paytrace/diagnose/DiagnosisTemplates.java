package com.paytrace.diagnose;

import com.paytrace.domain.Component;
import com.paytrace.domain.CorrelationKey;
import com.paytrace.domain.Direction;
import com.paytrace.domain.FindingCode;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import com.paytrace.domain.ResponseCode;
import com.paytrace.domain.TransactionTrace;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Plain-English sentences. Every number is read from the finding's evidence
 * (a timestamp delta, {@code waitedMs}, an amount, or how many evidence lines
 * there are), not from a scenario constant.
 */
public final class DiagnosisTemplates {

    private DiagnosisTemplates() {
    }

    public static String explain(FindingCode code, Component component, List<LogEvent> evidence) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(evidence, "evidence");
        if (evidence.isEmpty()) {
            throw new IllegalArgumentException("evidence must not be empty");
        }
        return switch (code) {
            case PROCESSED_AFTER_REVERSAL -> processedAfterReversal(evidence);
            case REVERSAL_UNCONFIRMED -> reversalUnconfirmed(evidence);
            case LOST_BETWEEN_HOPS -> lostBetweenHops(evidence);
            case NO_RESPONSE_FROM_COMPONENT -> noResponse(evidence);
            case TIMEOUT -> timeout(evidence);
            case LATE_RESPONSE_REVERSED -> lateResponse(evidence);
            case TECHNICAL_DECLINE -> responseCode(evidence, false);
            case BUSINESS_DECLINE -> responseCode(evidence, true);
            case SUSPECTED_DUPLICATE -> duplicate(evidence);
            case RETRANSMISSION -> retransmission(evidence);
            case SLOW_COMPONENT -> slow(evidence);
            case INSUFFICIENT_EVIDENCE -> text(
                    "Transaction %s cannot be judged from the lines that remain.", key(evidence));
            case NONE -> throw new IllegalArgumentException("NONE has no finding");
        };
    }

    /**
     * @param missing what the logs do not show, without a leading "missing"
     */
    public static String cannotJudge(CorrelationKey key, String missing) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(missing, "missing");
        if (missing.isBlank()) {
            throw new IllegalArgumentException("missing must not be blank");
        }
        return text("Transaction %s cannot be judged: missing %s.", key, missing);
    }

    /**
     * Supporting sentence for a finding that sits under
     * {@link FindingCode#PROCESSED_AFTER_REVERSAL}. That root cause leaves
     * the money state open, so the supporting line only states its own fact.
     */
    public static String supportingFact(FindingCode code, List<LogEvent> evidence) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(evidence, "evidence");
        if (evidence.isEmpty()) {
            throw new IllegalArgumentException("evidence must not be empty");
        }
        return switch (code) {
            case LATE_RESPONSE_REVERSED -> lateResponseFact(evidence);
            case TIMEOUT -> timeoutFact(evidence);
            case SLOW_COMPONENT -> slowFact(evidence);
            default -> explain(code, evidence.get(0).component(), evidence);
        };
    }

    public static String approved(TransactionTrace trace) {
        Objects.requireNonNull(trace, "trace");
        for (LogEvent event : trace.events()) {
            if ("DISPENSED".equals(event.eventType())) {
                return text("Transaction %s was approved and cash was dispensed.", trace.key());
            }
        }
        return text("Transaction %s was approved.", trace.key());
    }

    private static String processedAfterReversal(List<LogEvent> evidence) {
        LogEvent reversal = require(evidence, event -> event.mti() != null && event.mti().isReversal()
                && event.mti().isRequest(), "reversal request");
        LogEvent request = require(evidence, event -> event.mti() == Mti.FINANCIAL_REQUEST, "0200");
        LogEvent approval = find(evidence, event -> event.mti() == Mti.FINANCIAL_RESPONSE
                && "00".equals(event.responseCode()));
        long afterMs = Duration.between(reversal.timestamp(), request.timestamp()).toMillis();
        if (approval != null) {
            return text("Transaction %s is inconsistent: a retransmitted 0200 with the same STAN reached %s "
                            + "%,d ms after the reversal and was approved. Funds may be held without cash "
                            + "dispensed; manual check required.",
                    key(evidence), article(request.component()), afterMs);
        }
        return text("Transaction %s is inconsistent: a retransmitted 0200 with the same STAN reached %s "
                        + "%,d ms after the reversal. Funds may be held without cash dispensed; manual check required.",
                key(evidence), article(request.component()), afterMs);
    }

    private static String reversalUnconfirmed(List<LogEvent> evidence) {
        LogEvent request = evidence.get(0);
        if (evidence.size() == 1) {
            return text("Transaction %s is inconsistent: reversal %s at %s was not confirmed.",
                    key(evidence), request.mti().code(), request.timestamp());
        }
        LogEvent response = evidence.get(1);
        long afterMs = Duration.between(request.timestamp(), response.timestamp()).toMillis();
        return text("Transaction %s is inconsistent: reversal %s at %s was not confirmed; %s arrived after %,d ms.",
                key(evidence), request.mti().code(), request.timestamp(), response.mti().code(), afterMs);
    }

    private static String lostBetweenHops(List<LogEvent> evidence) {
        LogEvent send = evidence.get(0);
        Component destination = send.peer() != null ? send.peer() : send.component().next().orElse(null);
        if (destination == null) {
            throw new IllegalArgumentException("lost-hop evidence does not name a destination");
        }
        return text("Transaction %s failed: %s sent the 0200 to %s at %s, but %s never logged receiving it. "
                        + "Check the %s->%s link.",
                key(evidence),
                article(send.component()),
                article(destination),
                send.timestamp(),
                article(destination),
                send.component().name(),
                destination.name());
    }

    private static String noResponse(List<LogEvent> evidence) {
        LogEvent recv = evidence.get(0);
        return text("Transaction %s failed: %s received the 0200 at %s but never sent it onward or back.",
                key(evidence), article(recv.component()), recv.timestamp());
    }

    private static String timeout(List<LogEvent> evidence) {
        return text("Transaction %s failed: the ATM timed out after %,d ms and no 0210 arrived. "
                        + "No cash was dispensed.",
                key(evidence), waitedMs(evidence));
    }

    private static String timeoutFact(List<LogEvent> evidence) {
        return text("Transaction %s: the ATM timed out after %,d ms and no 0210 arrived.",
                key(evidence), waitedMs(evidence));
    }

    private static String lateResponse(List<LogEvent> evidence) {
        LateResponse late = lateResponseTimes(evidence);
        if (late.confirmed()) {
            return text("Transaction %s failed: the issuer approved after %,d ms, but the ATM timed out at "
                            + "%,d ms and sent a reversal (0400), which was confirmed (0410). The customer "
                            + "was not debited; no cash was dispensed.",
                    key(evidence), late.approvedAfterMs(), late.waitedMs());
        }
        return text("Transaction %s failed: a 0210 arrived after %,d ms, after the ATM had stopped waiting. "
                        + "No cash was dispensed.",
                key(evidence), late.approvedAfterMs());
    }

    private static String lateResponseFact(List<LogEvent> evidence) {
        LateResponse late = lateResponseTimes(evidence);
        if (late.confirmed()) {
            return text("Transaction %s: the issuer approved after %,d ms, but the ATM timed out at "
                            + "%,d ms and sent a reversal (0400), which was confirmed (0410).",
                    key(evidence), late.approvedAfterMs(), late.waitedMs());
        }
        return text("Transaction %s: a 0210 arrived after %,d ms, after the ATM had stopped waiting.",
                key(evidence), late.approvedAfterMs());
    }

    private static LateResponse lateResponseTimes(List<LogEvent> evidence) {
        LogEvent start = require(evidence, event -> event.component() == Component.ATM_GATEWAY
                && event.direction() == Direction.SEND
                && event.mti() == Mti.FINANCIAL_REQUEST, "ATM 0200");
        LogEvent approval = require(evidence, event -> event.mti() == Mti.FINANCIAL_RESPONSE, "0210");
        long approvedAfter = Duration.between(start.timestamp(), approval.timestamp()).toMillis();
        boolean confirmed = find(evidence, event -> event.mti() == Mti.REVERSAL_RESPONSE) != null
                && find(evidence, event -> event.mti() == Mti.REVERSAL_REQUEST) != null;
        return new LateResponse(approvedAfter, waitedMs(evidence), confirmed);
    }

    private static String responseCode(List<LogEvent> evidence, boolean business) {
        LogEvent response = evidence.get(0);
        String code = response.responseCode();
        String meaning = ResponseCode.fromCode(code).map(ResponseCode::description).orElse(code);
        if (business) {
            return text("Transaction %s was declined: response code %s (%s).", key(evidence), code, meaning);
        }
        return text("Transaction %s failed: response code %s (%s).", key(evidence), code, meaning);
    }

    private static String duplicate(List<LogEvent> evidence) {
        LogEvent later = evidence.get(0);
        LogEvent earlier = evidence.get(1);
        long seconds = Duration.between(earlier.timestamp(), later.timestamp()).abs().toSeconds();
        return text("Transaction %s may be a duplicate of %s: same card %s, amount %,d and terminal %s, "
                        + "both approved %,d s apart.",
                later.key(),
                earlier.key(),
                later.maskedPan(),
                later.amountMinor(),
                later.key().terminalId(),
                seconds);
    }

    private static String retransmission(List<LogEvent> evidence) {
        Map<Component, Integer> counts = new LinkedHashMap<>();
        for (Component component : Component.values()) {
            counts.put(component, 0);
        }
        for (LogEvent event : evidence) {
            counts.merge(event.component(), 1, Integer::sum);
        }
        List<Component> repeated = new ArrayList<>();
        for (Map.Entry<Component, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > 0) {
                repeated.add(entry.getKey());
            }
        }
        if (repeated.size() == 1) {
            Component where = repeated.get(0);
            return text("Transaction %s was retransmitted: %s logged the 0200 %d times for the same STAN.",
                    key(evidence), article(where), counts.get(where));
        }
        int first = counts.get(repeated.get(0));
        boolean sameCount = true;
        for (Component component : repeated) {
            if (counts.get(component) != first) {
                sameCount = false;
                break;
            }
        }
        if (sameCount) {
            return text("Transaction %s was retransmitted: %s each logged the 0200 %d times for the same STAN.",
                    key(evidence), list(repeated), first);
        }
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < repeated.size(); i++) {
            Component component = repeated.get(i);
            int count = counts.get(component);
            if (i == 0) {
                parts.add(article(component) + " logged the 0200 " + count + " times");
            } else {
                parts.add(article(component) + " " + count + " times");
            }
        }
        return text("Transaction %s was retransmitted: %s for the same STAN.",
                key(evidence), join(parts));
    }

    private static String slow(List<LogEvent> evidence) {
        SlowHop hop = slowHop(evidence);
        return text("Transaction %s was approved, but %s took %,d ms of the %,d ms total (%d%%).",
                key(evidence), article(hop.component()), hop.processingMs(), hop.totalMs(), hop.percent());
    }

    private static String slowFact(List<LogEvent> evidence) {
        SlowHop hop = slowHop(evidence);
        return text("Transaction %s: %s took %,d ms of the %,d ms total (%d%%).",
                key(evidence), article(hop.component()), hop.processingMs(), hop.totalMs(), hop.percent());
    }

    private static SlowHop slowHop(List<LogEvent> evidence) {
        if (evidence.size() < 4) {
            throw new IllegalArgumentException("slow-hop evidence needs the hop and the trace span");
        }
        LogEvent recv = evidence.get(0);
        LogEvent send = evidence.get(1);
        long processing = Duration.between(recv.timestamp(), send.timestamp()).toMillis();
        long total = Duration.between(evidence.get(2).timestamp(), evidence.get(3).timestamp()).toMillis();
        if (total <= 0) {
            total = processing;
        }
        long percent = total == 0 ? 0 : (processing * 100) / total;
        return new SlowHop(recv.component(), processing, total, percent);
    }

    private static long waitedMs(List<LogEvent> evidence) {
        LogEvent timeout = find(evidence, event -> "TIMEOUT".equals(event.eventType()));
        if (timeout != null && timeout.waitedMs() != null) {
            return timeout.waitedMs();
        }
        LogEvent start = find(evidence, event -> event.mti() == Mti.FINANCIAL_REQUEST);
        LogEvent end = timeout != null ? timeout : evidence.get(evidence.size() - 1);
        if (start == null) {
            throw new IllegalArgumentException("timeout evidence has no request");
        }
        return Duration.between(start.timestamp(), end.timestamp()).toMillis();
    }

    private static String key(List<LogEvent> evidence) {
        return evidence.get(0).key().toString();
    }

    private static String article(Component component) {
        return switch (component) {
            case ATM_GATEWAY -> "the ATM gateway";
            case SWITCH -> "the switch";
            case PAYMENT_HOST -> "the payment host";
            case ISSUER_BANK -> "the issuer";
        };
    }

    private static String list(List<Component> components) {
        List<String> names = new ArrayList<>();
        for (Component component : components) {
            names.add(article(component));
        }
        return join(names);
    }

    private static String join(List<String> parts) {
        if (parts.size() == 1) {
            return parts.get(0);
        }
        if (parts.size() == 2) {
            return parts.get(0) + " and " + parts.get(1);
        }
        return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
    }

    private static LogEvent require(List<LogEvent> evidence, Predicate<LogEvent> test, String name) {
        LogEvent found = find(evidence, test);
        if (found == null) {
            throw new IllegalArgumentException("evidence has no " + name);
        }
        return found;
    }

    private static LogEvent find(List<LogEvent> evidence, Predicate<LogEvent> test) {
        for (LogEvent event : evidence) {
            if (test.test(event)) {
                return event;
            }
        }
        return null;
    }

    private static String text(String template, Object... args) {
        return String.format(Locale.US, template, args);
    }

    private record LateResponse(long approvedAfterMs, long waitedMs, boolean confirmed) {
    }

    private record SlowHop(Component component, long processingMs, long totalMs, long percent) {
    }
}
