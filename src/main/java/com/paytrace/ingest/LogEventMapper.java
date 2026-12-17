package com.paytrace.ingest;

import com.paytrace.domain.Component;
import com.paytrace.domain.CorrelationKey;
import com.paytrace.domain.Direction;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;

import java.time.Instant;
import java.util.Map;

/**
 * Shared field mapping for both log formats.
 * SEND and RECV leave the component. TIMEOUT, DISPENSED and REVERSAL_SENT
 * stay on it, so they are {@link Direction#LOCAL} and keep their event name.
 */
final class LogEventMapper {

    private LogEventMapper() {
    }

    static LogEvent toEvent(Instant timestamp, Map<String, String> fields, String rawLine,
                             String sourceFile, int lineNo) {
        FullPan.rejectIfPresent(rawLine);

        String event = required(fields, "event");
        Direction direction = direction(event);
        Component component = component(required(fields, "comp"));
        Component peer = peer(fields);
        Mti mti = mti(event, fields.get("mti"));
        CorrelationKey key = new CorrelationKey(
                required(fields, "tid"),
                required(fields, "stan"),
                required(fields, "tdt"));
        String pan = blankToNull(fields.get("pan"));
        FullPan.rejectUnmaskedField(pan);

        return new LogEvent(
                timestamp,
                component,
                direction,
                event,
                mti,
                key,
                blankToNull(fields.get("rrn")),
                blankToNull(fields.get("rc")),
                longOrNull(fields.get("amount"), "amount"),
                pan,
                peer,
                waitedMs(fields.get("waitedMs")),
                sourceFile,
                lineNo
        );
    }

    private static Direction direction(String event) {
        return switch (event) {
            case "SEND" -> Direction.SEND;
            case "RECV" -> Direction.RECV;
            case "TIMEOUT", "DISPENSED", "REVERSAL_SENT" -> Direction.LOCAL;
            default -> throw new IllegalArgumentException("unknown event: " + event);
        };
    }

    private static Mti mti(String event, String code) {
        if (code == null || code.isBlank()) {
            if ("SEND".equals(event) || "RECV".equals(event)) {
                throw new IllegalArgumentException("missing mti");
            }
            return null;
        }
        try {
            return Mti.fromCode(code);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("unknown MTI: " + code);
        }
    }

    private static Component peer(Map<String, String> fields) {
        String from = blankToNull(fields.get("from"));
        String to = blankToNull(fields.get("to"));
        if (from != null && to != null) {
            throw new IllegalArgumentException("line has both from and to");
        }
        if (from == null && to == null) {
            return null;
        }
        return component(from != null ? from : to);
    }

    private static Component component(String name) {
        try {
            return Component.valueOf(name);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("unknown component: " + name);
        }
    }

    private static Long waitedMs(String raw) {
        Long value = longOrNull(raw, "waitedMs");
        if (value != null && value < 0) {
            throw new IllegalArgumentException("bad waitedMs");
        }
        return value;
    }

    private static Long longOrNull(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("bad " + name);
        }
    }

    private static String required(Map<String, String> fields, String name) {
        String value = blankToNull(fields.get(name));
        if (value == null) {
            throw new IllegalArgumentException("missing " + name);
        }
        return value;
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value;
    }
}
