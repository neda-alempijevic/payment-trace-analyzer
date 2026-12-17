package com.paytrace.simulate;

import com.paytrace.domain.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Disturbs simulated logs without touching the scenario each key was built
 * for. The only source of randomness is {@link Random}{@code (seed)}.
 * Clock skew is one offset per component, applied to every timestamp in
 * that component's file. The simulated header is never dropped or reordered.
 */
public final class LogNoiser {

    private static final Pattern KEY_VALUE_STAMP = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z)(.*)$");
    private static final Pattern PIPE_STAMP = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3})(\\|.*)$");

    private static final DateTimeFormatter KEY_VALUE_TIME = DateTimeFormatter
            .ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'")
            .withResolverStyle(ResolverStyle.STRICT)
            .withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter PIPE_TIME = DateTimeFormatter
            .ofPattern("uuuu-MM-dd HH:mm:ss.SSS")
            .withResolverStyle(ResolverStyle.STRICT)
            .withZone(ZoneOffset.UTC);

    public SimulationResult apply(SimulationResult result, NoiseOptions options, long seed) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(options, "options");

        Random random = new Random(seed);
        Map<Component, Duration> skew = skews(options, random);
        Map<Component, List<String>> lines = new EnumMap<>(Component.class);
        for (Component component : Component.values()) {
            lines.put(component, disturb(
                    result.linesByComponent().get(component),
                    skew.get(component),
                    options,
                    random));
        }
        return new SimulationResult(lines, result.expectedByCorrelationKey());
    }

    /** Inclusive range {@code [-max, max]}. Zero when the option is zero, and then no roll is used. */
    private static Map<Component, Duration> skews(NoiseOptions options, Random random) {
        Map<Component, Duration> skew = new EnumMap<>(Component.class);
        int max = options.maxClockSkewMs();
        for (Component component : Component.values()) {
            int millis = max == 0 ? 0 : random.nextInt(max * 2 + 1) - max;
            skew.put(component, Duration.ofMillis(millis));
        }
        return skew;
    }

    private static List<String> disturb(List<String> lines, Duration skew, NoiseOptions options, Random random) {
        List<String> headers = new ArrayList<>();
        List<String> body = new ArrayList<>();
        for (String line : lines) {
            if (ScenarioGenerator.HEADER.equals(line)) {
                headers.add(line);
            } else {
                body.add(shift(line, skew));
            }
        }

        List<String> noisy = new ArrayList<>();
        for (String line : body) {
            boolean drop = random.nextDouble() < options.dropLineRate();
            boolean duplicate = random.nextDouble() < options.duplicateLineRate();
            boolean garbage = random.nextDouble() < options.garbageLineRate();
            if (!drop) {
                noisy.add(line);
                if (duplicate) {
                    noisy.add(line);
                }
            }
            if (garbage) {
                noisy.add(garbage(random));
            }
        }
        if (options.shuffleWithinFile() && noisy.size() > 1) {
            Collections.shuffle(noisy, random);
        }

        List<String> out = new ArrayList<>(headers.size() + noisy.size());
        out.addAll(headers);
        out.addAll(noisy);
        return List.copyOf(out);
    }

    private static String shift(String line, Duration skew) {
        if (skew.isZero() || line == null) {
            return line;
        }
        Matcher keyValue = KEY_VALUE_STAMP.matcher(line);
        if (keyValue.matches()) {
            Instant stamped = Instant.parse(keyValue.group(1)).plus(skew);
            return KEY_VALUE_TIME.format(stamped) + keyValue.group(2);
        }
        Matcher pipe = PIPE_STAMP.matcher(line);
        if (pipe.matches()) {
            Instant stamped = LocalDateTime.parse(pipe.group(1), PIPE_TIME)
                    .toInstant(ZoneOffset.UTC)
                    .plus(skew);
            return PIPE_TIME.format(stamped) + pipe.group(2);
        }
        return line;
    }

    /** A truncated line or a line in an unknown format. Neither is a real log record. */
    private static String garbage(Random random) {
        return switch (random.nextInt(3)) {
            case 0 -> "2026-12-18T08:00:00.000Z level=INFO comp=ATM_GATEWAY event=SEND mti=02";
            case 1 -> "unknown-format line with no keys";
            default -> "2026-12-18 08:00:00.000|PAYMENT_HOST|RECV|0200";
        };
    }
}
