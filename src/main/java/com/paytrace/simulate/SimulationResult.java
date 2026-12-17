package com.paytrace.simulate;

import com.paytrace.domain.Component;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Lines for the four component logs, plus the scenario each correlation key
 * was built to show. Keys use {@code terminalId-stan-tdt}.
 */
public record SimulationResult(
        Map<Component, List<String>> linesByComponent,
        Map<String, Scenario> expectedByCorrelationKey) {

    public SimulationResult {
        Objects.requireNonNull(linesByComponent, "linesByComponent");
        Objects.requireNonNull(expectedByCorrelationKey, "expectedByCorrelationKey");

        EnumMap<Component, List<String>> lines = new EnumMap<>(Component.class);
        for (Component component : Component.values()) {
            List<String> componentLines = linesByComponent.get(component);
            lines.put(component, List.copyOf(componentLines == null ? List.of() : componentLines));
        }
        linesByComponent = Collections.unmodifiableMap(lines);
        expectedByCorrelationKey = Collections.unmodifiableMap(
                new LinkedHashMap<>(expectedByCorrelationKey));
    }
}
