package com.paytrace.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * One line from a simulated component log.
 * {@code maskedPan} may show at most the first 6 and last 4 digits, and
 * {@code mti} is absent for local events that never left the component.
 * {@code peer} is the other component on this hop when the line names
 * {@code from=} or {@code to=}. {@code waitedMs} is how long a local
 * timeout waited, when the line records it.
 */
public record LogEvent(
        Instant timestamp,
        Component component,
        Direction direction,
        String eventType,
        Mti mti,
        CorrelationKey key,
        String rrn,
        String responseCode,
        Long amountMinor,
        String maskedPan,
        Component peer,
        Long waitedMs,
        String sourceFile,
        int lineNumber
) {

    public LogEvent {
        Objects.requireNonNull(timestamp, "timestamp");
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(sourceFile, "sourceFile");
        if (lineNumber < 1) {
            throw new IllegalArgumentException("lineNumber must be >= 1");
        }
        if (waitedMs != null && waitedMs < 0) {
            throw new IllegalArgumentException("waitedMs must be >= 0");
        }
        if (maskedPan != null) {
            rejectExposedPan(maskedPan);
        }
    }

    public String evidence() {
        return sourceFile + ":" + lineNumber;
    }

    private static void rejectExposedPan(String maskedPan) {
        int digits = 0;
        int run = 0;
        for (int i = 0; i < maskedPan.length(); i++) {
            char c = maskedPan.charAt(i);
            if (c >= '0' && c <= '9') {
                digits++;
                run++;
                if (run > 6 || digits > 10) {
                    throw new IllegalArgumentException(
                            "maskedPan must not expose more than the first 6 and last 4 digits");
                }
            } else {
                run = 0;
            }
        }
    }
}
