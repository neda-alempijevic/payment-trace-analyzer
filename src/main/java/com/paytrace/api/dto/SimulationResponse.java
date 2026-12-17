package com.paytrace.api.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record SimulationResponse(
        UUID simulationId,
        List<String> files,
        Map<String, String> expectedRootCauseByKey) {
}
