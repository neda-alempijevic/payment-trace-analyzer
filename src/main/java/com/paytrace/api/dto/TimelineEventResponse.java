package com.paytrace.api.dto;

import java.time.Instant;
import java.util.Map;

public record TimelineEventResponse(
        Instant timestamp,
        String component,
        String direction,
        String eventType,
        String mti,
        String file,
        int lineNumber,
        Map<String, String> fields) {
}
