package com.paytrace.detect;

import java.time.Duration;
import java.util.Objects;

/**
 * Limits the detectors compare against. Spring binding is a later step;
 * {@link #defaults()} is what analysis uses until then.
 */
public record DetectorThresholds(
        Duration atmTimeout,
        Duration slowHop,
        Duration duplicateWindow,
        Duration reversalConfirm) {

    public DetectorThresholds {
        atmTimeout = positive(atmTimeout, "atmTimeout");
        slowHop = positive(slowHop, "slowHop");
        duplicateWindow = positive(duplicateWindow, "duplicateWindow");
        reversalConfirm = positive(reversalConfirm, "reversalConfirm");
    }

    public static DetectorThresholds defaults() {
        return new DetectorThresholds(
                Duration.ofMillis(3_000),
                Duration.ofMillis(1_500),
                Duration.ofSeconds(60),
                Duration.ofSeconds(10));
    }

    private static Duration positive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }
}
