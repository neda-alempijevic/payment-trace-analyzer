package com.paytrace.api.dto;

import java.util.List;

public record SimulationRequest(Long seed, List<String> scenarios) {
}
