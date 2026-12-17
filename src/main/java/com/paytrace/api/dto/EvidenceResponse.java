package com.paytrace.api.dto;

import java.util.Map;

public record EvidenceResponse(String file, int lineNumber, Map<String, String> fields) {
}
