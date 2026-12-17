package com.paytrace.ingest;

import com.paytrace.domain.LogEvent;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * {@code PAYMENT_HOST} and {@code ISSUER_BANK} lines. The timestamp has no
 * zone and is read as UTC. An empty column is an absent value.
 * Columns: {@code ts|comp|event|mti|tid|stan|tdt|rrn|rc|amount}.
 */
public final class PipeLineParser implements LogLineParser {

    static final int COLUMNS = 10;

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter
            .ofPattern("uuuu-MM-dd HH:mm:ss.SSS", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);

    private static final String[] NAMES = {
            "ts", "comp", "event", "mti", "tid", "stan", "tdt", "rrn", "rc", "amount"
    };

    @Override
    public boolean supports(String line) {
        return line != null && line.indexOf('|') >= 0;
    }

    @Override
    public Optional<LogEvent> parse(String line, String sourceFile, int lineNo) {
        if (line == null || !supports(line)) {
            throw new IllegalArgumentException("unsupported log line");
        }
        String content = line.strip();
        FullPan.rejectIfPresent(content);

        String[] columns = content.split("\\|", -1);
        if (columns.length != COLUMNS) {
            throw new IllegalArgumentException("expected " + COLUMNS + " fields but got " + columns.length);
        }
        Map<String, String> fields = new HashMap<>();
        for (int i = 1; i < NAMES.length; i++) {
            fields.put(NAMES[i], columns[i].trim());
        }
        return Optional.of(LogEventMapper.toEvent(
                timestamp(columns[0].trim()), fields, content, sourceFile, lineNo));
    }

    private static Instant timestamp(String text) {
        try {
            return LocalDateTime.parse(text, TIMESTAMP).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("bad timestamp");
        }
    }
}
