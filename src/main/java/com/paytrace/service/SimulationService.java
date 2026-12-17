package com.paytrace.service;

import com.paytrace.api.dto.SimulationResponse;
import com.paytrace.domain.Component;
import com.paytrace.simulate.LogNoiser;
import com.paytrace.simulate.NoiseOptions;
import com.paytrace.simulate.Scenario;
import com.paytrace.simulate.ScenarioGenerator;
import com.paytrace.simulate.SimulatedLogWriter;
import com.paytrace.simulate.SimulationResult;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class SimulationService {

    private final ScenarioGenerator generator;
    private final SimulatedLogWriter writer = new SimulatedLogWriter();
    private final Map<UUID, StoredSimulation> simulations = new ConcurrentHashMap<>();

    public SimulationService(ScenarioGenerator generator) {
        this.generator = generator;
    }

    /**
     * @param scenarioNames absent or empty means every scenario
     */
    public SimulationResponse generate(long seed, List<String> scenarioNames) {
        return generate(seed, scenarioNames, false);
    }

    /**
     * @param noise when true, {@link NoiseOptions#realistic()} is applied with the same seed
     */
    public SimulationResponse generate(long seed, List<String> scenarioNames, boolean noise) {
        Set<Scenario> scenarios = scenarios(scenarioNames);
        SimulationResult result = generator.generate(scenarios, seed);
        if (noise) {
            result = new LogNoiser().apply(result, NoiseOptions.realistic(), seed);
        }
        UUID id = UUID.randomUUID();
        try {
            Path directory = Files.createTempDirectory("paytrace-");
            writer.write(result, directory);
            List<String> files = new ArrayList<>();
            for (Component component : Component.values()) {
                files.add(component.name() + ".log");
            }
            Map<String, String> expected = new LinkedHashMap<>();
            result.expectedByCorrelationKey().forEach((key, scenario) ->
                    expected.put(key, scenario.expectedRootCause()));
            simulations.put(id, new StoredSimulation(id, seed, directory, files));
            return new SimulationResponse(id, List.copyOf(files), Map.copyOf(expected));
        } catch (IOException ex) {
            throw new IllegalStateException("Could not write the simulated logs", ex);
        }
    }

    public StoredSimulation get(UUID id) {
        StoredSimulation stored = simulations.get(id);
        if (stored == null) {
            throw new UnknownResourceException("Unknown simulation: " + id);
        }
        return stored;
    }

    private static Set<Scenario> scenarios(List<String> names) {
        if (names == null || names.isEmpty()) {
            return EnumSet.allOf(Scenario.class);
        }
        EnumSet<Scenario> set = EnumSet.noneOf(Scenario.class);
        for (String name : names) {
            String token = safeScenarioName(name);
            if (token == null) {
                throw new InvalidRequestException("Unknown scenario");
            }
            try {
                set.add(Scenario.valueOf(token));
            } catch (IllegalArgumentException ex) {
                throw new InvalidRequestException("Unknown scenario: " + token);
            }
        }
        return set;
    }

    /**
     * Echo a scenario token only when it cannot be a card number.
     * Anything else is reported as an unknown scenario with no echo.
     */
    private static String safeScenarioName(String name) {
        if (name == null) {
            return null;
        }
        String token = name.strip();
        if (token.isEmpty() || token.length() > 40 || !token.matches("[A-Z0-9_]+")) {
            return null;
        }
        boolean allDigits = true;
        for (int i = 0; i < token.length(); i++) {
            if (!Character.isDigit(token.charAt(i))) {
                allDigits = false;
                break;
            }
        }
        return allDigits ? null : token;
    }
}
