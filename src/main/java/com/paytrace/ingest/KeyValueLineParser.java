package com.paytrace.ingest;

import com.paytrace.domain.LogEvent;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * {@code ATM_GATEWAY} and {@code SWITCH} lines:
 * {@code 2026-12-18T09:14:03.120Z level=INFO comp=ATM_GATEWAY event=SEND ...}.
 */
public final class KeyValueLineParser implements LogLineParser {

    private static final Pattern SUPPORTED = Pattern.compile(
            "^\\d{4}-\\d{2}-\\d{2}T\\S+\\s+\\S+=");

    @Override
    public boolean supports(String line) {
        return line != null && SUPPORTED.matcher(line.strip()).find();
    }

    @Override
    public Optional<LogEvent> parse(String line, String sourceFile, int lineNo) {
        if (line == null || !supports(line)) {
            throw new IllegalArgumentException("unsupported log line");
        }
        String content = line.strip();
        FullPan.rejectIfPresent(content);

        int split = content.indexOf(' ');
        Instant timestamp = timestamp(content.substring(0, split));
        Map<String, String> fields = fields(content.substring(split + 1).trim());
        return Optional.of(LogEventMapper.toEvent(timestamp, fields, content, sourceFile, lineNo));
    }

    private static Instant timestamp(String text) {
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("bad timestamp");
        }
    }

    private static Map<String, String> fields(String rest) {
        Map<String, String> fields = new HashMap<>();
        if (rest.isEmpty()) {
            throw new IllegalArgumentException("expected key=value");
        }
        for (String token : rest.split("\\s+")) {
            int eq = token.indexOf('=');
            if (eq <= 0) {
                throw new IllegalArgumentException("expected key=value");
            }
            fields.put(token.substring(0, eq), token.substring(eq + 1));
        }
        return fields;
    }
}
