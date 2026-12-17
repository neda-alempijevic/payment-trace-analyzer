package com.paytrace.simulate;

import com.paytrace.domain.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

/**
 * Writes one simulated log per component. The file name is the component
 * name, for example {@code ATM_GATEWAY.log}.
 */
public final class SimulatedLogWriter {

    public void write(SimulationResult result, Path directory) throws IOException {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(directory, "directory");
        Files.createDirectories(directory);
        for (Component component : Component.values()) {
            List<String> lines = result.linesByComponent().get(component);
            Path file = directory.resolve(component.name() + ".log");
            Files.write(file, lines, StandardCharsets.UTF_8);
        }
    }

    public static void main(String[] args) throws IOException {
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 42L;
        Path directory = args.length > 1 ? Path.of(args[1]) : Path.of("samples");
        SimulationResult result = new ScenarioGenerator()
                .generate(EnumSet.allOf(Scenario.class), seed);
        new SimulatedLogWriter().write(result, directory);
    }
}
