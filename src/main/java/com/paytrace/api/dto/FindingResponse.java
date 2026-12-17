package com.paytrace.api.dto;

import java.util.List;

public record FindingResponse(
        String code,
        String severity,
        String component,
        String message,
        List<EvidenceResponse> evidence) {
}
