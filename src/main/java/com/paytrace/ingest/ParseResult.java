package com.paytrace.ingest;

import com.paytrace.domain.LogEvent;

import java.util.List;

public record ParseResult(List<LogEvent> events, List<ParseError> errors) {

    public ParseResult {
        events = List.copyOf(events);
        errors = List.copyOf(errors);
    }
}
