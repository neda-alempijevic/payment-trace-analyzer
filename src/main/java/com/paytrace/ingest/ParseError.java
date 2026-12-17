package com.paytrace.ingest;

import java.util.Objects;

public record ParseError(String sourceFile, int lineNo, String rawLine, String reason) {

    public ParseError {
        Objects.requireNonNull(sourceFile, "sourceFile");
        Objects.requireNonNull(rawLine, "rawLine");
        Objects.requireNonNull(reason, "reason");
        if (lineNo < 1) {
            throw new IllegalArgumentException("lineNo must be >= 1");
        }
        if (reason.isBlank()) {
            throw new IllegalArgumentException("reason must not be blank");
        }
    }
}
