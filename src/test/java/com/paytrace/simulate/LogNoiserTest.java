package com.paytrace.simulate;

import com.paytrace.domain.Component;
import com.paytrace.domain.LogEvent;
import com.paytrace.ingest.KeyValueLineParser;
import com.paytrace.ingest.LogIngestionService;
import com.paytrace.ingest.ParseError;
import com.paytrace.ingest.ParseResult;
import com.paytrace.ingest.PipeLineParser;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogNoiserTest {

    private final ScenarioGenerator generator = new ScenarioGenerator();
    private final LogNoiser noiser = new LogNoiser();
    private final LogIngestionService ingestion = new LogIngestionService(List.of(
            new KeyValueLineParser(),
            new PipeLineParser()));

    @Test
    void sameSeedProducesTheSameLogs() {
        SimulationResult clean = generator.generate(EnumSet.allOf(Scenario.class), 42);
        SimulationResult first = noiser.apply(clean, NoiseOptions.realistic(), 7);
        SimulationResult second = noiser.apply(clean, NoiseOptions.realistic(), 7);

        assertEquals(first, second);
        assertEquals(clean.expectedByCorrelationKey(), first.expectedByCorrelationKey());
        assertNotEquals(first.linesByComponent(),
                noiser.apply(clean, NoiseOptions.realistic(), 8).linesByComponent());
    }

    @Test
    void noneLeavesTheGeneratedLinesUntouched() {
        SimulationResult clean = generator.generate(EnumSet.allOf(Scenario.class), 42);

        assertEquals(clean, noiser.apply(clean, NoiseOptions.none(), 99));
    }

    @Test
    void headerStaysWhenEveryDataLineIsDropped() {
        SimulationResult clean = generator.generate(EnumSet.allOf(Scenario.class), 3);
        SimulationResult dropped = noiser.apply(clean, new NoiseOptions(1, 0, true, 0, 0), 1);

        for (Component component : Component.values()) {
            assertEquals(List.of(ScenarioGenerator.HEADER), dropped.linesByComponent().get(component),
                    component::name);
        }
    }

    @Test
    void realisticNoiseKeepsTheHeaderAndOneClockOffsetPerComponent() {
        SimulationResult clean = generator.generate(EnumSet.allOf(Scenario.class), 11);
        SimulationResult noisy = noiser.apply(clean, new NoiseOptions(0, 0, false, 200, 0), 11);

        boolean anyShift = false;
        for (Component component : Component.values()) {
            List<String> original = clean.linesByComponent().get(component);
            List<String> shifted = noisy.linesByComponent().get(component);
            assertEquals(ScenarioGenerator.HEADER, shifted.get(0));
            assertEquals(1, shifted.stream().filter(ScenarioGenerator.HEADER::equals).count());

            List<LogEvent> before = events(original, component);
            List<LogEvent> after = events(shifted, component);
            assertEquals(before.size(), after.size());
            if (before.isEmpty()) {
                continue;
            }
            long delta = Duration.between(before.get(0).timestamp(), after.get(0).timestamp()).toMillis();
            assertTrue(delta >= -200 && delta <= 200, () -> component + " skew " + delta);
            for (int i = 0; i < before.size(); i++) {
                assertEquals(delta, Duration.between(
                        before.get(i).timestamp(), after.get(i).timestamp()).toMillis(),
                        component::name);
            }
            anyShift = anyShift || delta != 0;
        }
        assertTrue(anyShift, "expected at least one component clock to move");
    }

    @Test
    void garbageLinesAreParseErrors() {
        SimulationResult clean = generator.generate(EnumSet.of(Scenario.HAPPY_PATH), 5);
        SimulationResult noisy = noiser.apply(clean, new NoiseOptions(0, 0, false, 0, 1), 5);

        int garbage = 0;
        for (Component component : Component.values()) {
            List<String> lines = noisy.linesByComponent().get(component);
            ParseResult parsed = ingestion.ingest(component.name() + ".log", lines);
            assertEquals(ScenarioGenerator.HEADER, lines.get(0));
            for (ParseError error : parsed.errors()) {
                garbage++;
                assertTrue(error.rawLine().startsWith("unknown-format")
                                || error.rawLine().endsWith("mti=02")
                                || error.rawLine().endsWith("|0200"),
                        error.rawLine());
            }
            int skipped = 0;
            for (String line : lines) {
                if (line.isBlank() || line.stripLeading().startsWith("#")) {
                    skipped++;
                }
            }
            assertEquals(lines.size(), parsed.events().size() + parsed.errors().size() + skipped);
        }
        assertTrue(garbage > 0);
    }

    private List<LogEvent> events(List<String> lines, Component component) {
        ParseResult parsed = ingestion.ingest(component.name() + ".log", lines);
        assertEquals(List.of(), parsed.errors(), parsed.errors()::toString);
        return parsed.events();
    }
}
