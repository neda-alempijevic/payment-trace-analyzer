package com.paytrace.domain;

import java.util.List;
import java.util.Objects;

/**
 * One rule result.
 * {@code component} is the hop the rule is about, when the rule has one.
 * It is absent when one finding covers several hops.
 * {@code evidence} is the log lines the result is based on: at least one,
 * each with a source file and a line number.
 */
public record Finding(
        FindingCode code,
        Severity severity,
        Component component,
        String message,
        List<LogEvent> evidence) {

    public Finding {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(evidence, "evidence");
        if (code == FindingCode.NONE) {
            throw new IllegalArgumentException("NONE is not a finding");
        }
        if (message.isBlank()) {
            throw new IllegalArgumentException("message must not be blank");
        }
        if (evidence.isEmpty()) {
            throw new IllegalArgumentException("evidence must not be empty");
        }
        evidence = List.copyOf(evidence);
    }
}
