package com.paytrace.ingest;

import com.paytrace.domain.LogEvent;

import java.util.Optional;

/**
 * Reads one simulated log format. The first parser that {@link #supports}
 * a line is the one that reads it.
 */
public interface LogLineParser {

    boolean supports(String line);

    /**
     * @throws IllegalArgumentException when {@code line} is in this format but cannot be read
     */
    Optional<LogEvent> parse(String line, String sourceFile, int lineNo);
}
