package com.paytrace.simulate;

/**
 * How far {@link LogNoiser} may disturb a clean simulated log.
 * Rates are fractions of the data lines in each file, from 0 to 1.
 */
public record NoiseOptions(
        double dropLineRate,
        double duplicateLineRate,
        boolean shuffleWithinFile,
        int maxClockSkewMs,
        double garbageLineRate) {

    public NoiseOptions {
        rate(dropLineRate, "dropLineRate");
        rate(duplicateLineRate, "duplicateLineRate");
        rate(garbageLineRate, "garbageLineRate");
        if (maxClockSkewMs < 0) {
            throw new IllegalArgumentException("maxClockSkewMs must be >= 0");
        }
    }

    /** Leave every line as the generator wrote it. */
    public static NoiseOptions none() {
        return new NoiseOptions(0, 0, false, 0, 0);
    }

    /** Gaps, copies, reordering, clock skew and garbage, all mild. */
    public static NoiseOptions realistic() {
        return new NoiseOptions(0.05, 0.05, true, 200, 0.02);
    }

    private static void rate(double value, String name) {
        if (Double.isNaN(value) || value < 0 || value > 1) {
            throw new IllegalArgumentException(name + " must be between 0 and 1");
        }
    }
}
