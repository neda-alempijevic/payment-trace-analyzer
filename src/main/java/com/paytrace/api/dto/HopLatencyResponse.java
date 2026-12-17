package com.paytrace.api.dto;

public record HopLatencyResponse(String component, String requestMti, long latencyMs) {
}
