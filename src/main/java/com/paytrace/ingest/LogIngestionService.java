package com.paytrace.ingest;

import com.paytrace.domain.LogEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads a simulated log with the first parser that supports each line.
 * A line that cannot be read becomes a {@link ParseError}; later lines are
 * still read. Blank lines and lines whose first non-whitespace character is
 * {@code '#'} are skipped.
 */
public final class LogIngestionService {

    private final List<LogLineParser> parsers;

    public LogIngestionService(List<LogLineParser> parsers) {
        this.parsers = List.copyOf(parsers);
    }

    public ParseResult ingest(String sourceFile, List<String> lines) {
        Objects.requireNonNull(sourceFile, "sourceFile");
        Objects.requireNonNull(lines, "lines");

        List<LogEvent> events = new ArrayList<>();
        List<ParseError> errors = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            int lineNo = i + 1;
            String raw = lines.get(i);
            if (raw == null || raw.isBlank() || raw.stripLeading().startsWith("#")) {
                continue;
            }
            try {
                readLine(sourceFile, lineNo, raw, events);
            } catch (RuntimeException ex) {
                errors.add(new ParseError(sourceFile, lineNo, raw, reason(ex)));
            }
        }
        return new ParseResult(events, errors);
    }

    public ParseResult ingest(Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        Path name = file.getFileName();
        String sourceFile = name == null ? file.toString() : name.toString();
        return ingest(sourceFile, Files.readAllLines(file, StandardCharsets.UTF_8));
    }

    private void readLine(String sourceFile, int lineNo, String raw, List<LogEvent> events) {
        String content = raw.strip();
        for (LogLineParser parser : parsers) {
            if (!parser.supports(content)) {
                continue;
            }
            Optional<LogEvent> event = parser.parse(content, sourceFile, lineNo);
            if (event.isEmpty()) {
                throw new IllegalArgumentException("failed to parse line");
            }
            events.add(event.get());
            return;
        }
        throw new IllegalArgumentException("unrecognized log line");
    }

    private static String reason(RuntimeException ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            return "failed to parse line";
        }
        return message;
    }
}
