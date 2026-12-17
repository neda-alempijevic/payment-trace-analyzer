package com.paytrace.diagnose;

import com.paytrace.correlate.TraceCorrelator;
import com.paytrace.detect.RetransmissionDetector;
import com.paytrace.detect.TraceFixture;
import com.paytrace.domain.Component;
import com.paytrace.domain.FindingCode;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import com.paytrace.domain.Outcome;
import com.paytrace.domain.Severity;
import com.paytrace.domain.TransactionDiagnosis;
import com.paytrace.domain.TransactionTrace;
import com.paytrace.ingest.KeyValueLineParser;
import com.paytrace.ingest.LogIngestionService;
import com.paytrace.ingest.ParseError;
import com.paytrace.ingest.ParseResult;
import com.paytrace.ingest.PipeLineParser;
import com.paytrace.simulate.LogNoiser;
import com.paytrace.simulate.NoiseOptions;
import com.paytrace.simulate.Scenario;
import com.paytrace.simulate.ScenarioGenerator;
import com.paytrace.simulate.SimulationResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Realistic noise must not invent a confident root cause. The printed match
 * rate is how often the clean scenario's root cause survived; the rest may
 * only be {@link FindingCode#INSUFFICIENT_EVIDENCE}.
 */
class NoisyScenarioTest {

    private final ScenarioGenerator generator = new ScenarioGenerator();
    private final LogNoiser noiser = new LogNoiser();
    private final LogIngestionService ingestion = new LogIngestionService(List.of(
            new KeyValueLineParser(),
            new PipeLineParser()));
    private final TraceCorrelator correlator = new TraceCorrelator();
    private final DiagnosisEngine engine = new DiagnosisEngine();

    @Test
    void realisticNoiseNeverInventsADifferentRootCause() {
        EnumMap<Scenario, int[]> stats = new EnumMap<>(Scenario.class);
        for (Scenario scenario : Scenario.values()) {
            stats.put(scenario, new int[2]);
        }
        List<String> problems = new ArrayList<>();
        int parseErrors = 0;

        for (long seed = 1; seed <= 50; seed++) {
            long current = seed;
            SimulationResult clean = generator.generate(EnumSet.allOf(Scenario.class), current);
            SimulationResult noisy = noiser.apply(clean, NoiseOptions.realistic(), seed);
            List<LogEvent> events = new ArrayList<>();
            for (Component component : Component.values()) {
                List<String> lines = noisy.linesByComponent().get(component);
                assertEquals(ScenarioGenerator.HEADER, lines.get(0), () -> "seed " + current + " " + component);
                ParseResult parsed = ingestion.ingest(component.name() + ".log", lines);
                events.addAll(parsed.events());
                parseErrors += parsed.errors().size();
                assertAccountedFor(lines, parsed);
            }

            Map<String, TransactionDiagnosis> byKey = new LinkedHashMap<>();
            for (TransactionDiagnosis diagnosis : engine.diagnose(correlator.correlate(events, Map.of()))) {
                byKey.put(diagnosis.key().toString(), diagnosis);
            }

            List<String> duplicateKeys = new ArrayList<>();
            for (Map.Entry<String, Scenario> entry : noisy.expectedByCorrelationKey().entrySet()) {
                if (entry.getValue() == Scenario.DUPLICATE_TRANSACTION) {
                    duplicateKeys.add(entry.getKey());
                }
            }
            assertEquals(2, duplicateKeys.size(), () -> "seed " + current);

            for (Map.Entry<String, Scenario> entry : noisy.expectedByCorrelationKey().entrySet()) {
                Scenario scenario = entry.getValue();
                FindingCode expected = expectedRoot(scenario, entry.getKey(), duplicateKeys);
                TransactionDiagnosis diagnosis = byKey.get(entry.getKey());
                int[] bucket = stats.get(scenario);
                bucket[1]++;
                if (diagnosis == null) {
                    problems.add("seed " + seed + " " + scenario + " " + entry.getKey() + " produced no trace");
                    continue;
                }
                FindingCode actual = diagnosis.rootCause();
                if (actual == expected) {
                    bucket[0]++;
                } else if (actual != FindingCode.INSUFFICIENT_EVIDENCE) {
                    problems.add("seed " + seed + " " + scenario + " " + entry.getKey()
                            + " expected " + expected + " or INSUFFICIENT_EVIDENCE but was " + actual
                            + " (" + diagnosis.outcome() + "): " + diagnosis.summary());
                }
                if (scenario == Scenario.HAPPY_PATH) {
                    assertTrue(actual == FindingCode.NONE || actual == FindingCode.INSUFFICIENT_EVIDENCE,
                            () -> "seed " + current + " false alarm " + actual + ": " + diagnosis.summary());
                }
            }
        }

        System.out.println("Noise match rate (seeds 1..50, NoiseOptions.realistic())");
        for (Scenario scenario : Scenario.values()) {
            int[] bucket = stats.get(scenario);
            double percent = bucket[1] == 0 ? 0 : (100.0 * bucket[0]) / bucket[1];
            System.out.printf(Locale.US, "%-24s %d/%d (%.0f%%)%n", scenario, bucket[0], bucket[1], percent);
        }
        assertTrue(parseErrors > 0, "garbage lines should become parse errors");
        assertTrue(problems.isEmpty(), () -> String.join("\n", problems.stream().limit(25).toList()));
    }

    @Test
    void reversalResponseLoggedBeforeTheRequestIsNotUnconfirmed() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.ATM_GATEWAY, Mti.FINANCIAL_REQUEST, Component.SWITCH);
        fixture.recv(20, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.ATM_GATEWAY);
        fixture.send(25, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.PAYMENT_HOST);
        fixture.recv(45, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.send(50, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.recv(70, Component.ISSUER_BANK, Mti.FINANCIAL_REQUEST, null);
        fixture.timeout(3_000, 3_000);
        fixture.send(3_010, Component.ATM_GATEWAY, Mti.REVERSAL_REQUEST, Component.SWITCH);
        fixture.recv(3_030, Component.SWITCH, Mti.REVERSAL_REQUEST, Component.ATM_GATEWAY);
        fixture.sendResponse(2_900, Component.ISSUER_BANK, Mti.REVERSAL_RESPONSE, "00", null);
        fixture.sendResponse(3_600, Component.ISSUER_BANK, Mti.FINANCIAL_RESPONSE, "00", null);
        TransactionTrace trace = fixture.trace();

        TransactionDiagnosis diagnosis = engine.diagnose(List.of(trace)).get(0);

        assertEquals(FindingCode.LATE_RESPONSE_REVERSED, diagnosis.rootCause());
        assertEquals(Outcome.FAILED, diagnosis.outcome());
        assertFalse(diagnosis.allFindings().stream()
                .anyMatch(finding -> finding.code() == FindingCode.REVERSAL_UNCONFIRMED));
        assertFalse(diagnosis.summary().contains("not confirmed"), diagnosis.summary());
    }

    @Test
    void atmOnlyLinesAreNotAJudgement() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.ATM_GATEWAY, Mti.FINANCIAL_REQUEST, Component.SWITCH);
        fixture.recvResponse(400, Component.ATM_GATEWAY, Mti.FINANCIAL_RESPONSE, "00", Component.SWITCH);
        fixture.dispensed(430);
        TransactionTrace trace = fixture.trace();

        TransactionDiagnosis diagnosis = engine.diagnose(List.of(trace)).get(0);

        assertEquals(FindingCode.INSUFFICIENT_EVIDENCE, diagnosis.rootCause());
        assertEquals(Outcome.UNKNOWN, diagnosis.outcome());
        assertEquals(Severity.WARNING, diagnosis.rootFinding().severity());
        assertFalse(diagnosis.rootFinding().evidence().isEmpty());
        assertTrue(diagnosis.summary().contains(trace.key().toString()), diagnosis.summary());
        assertTrue(diagnosis.summary().contains("missing"), diagnosis.summary());
        assertTrue(diagnosis.summary().contains("ATM gateway"), diagnosis.summary());
    }

    @Test
    void identicalDuplicatedLineIsNotARetransmission() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.ATM_GATEWAY, Mti.FINANCIAL_REQUEST, Component.SWITCH);
        fixture.recv(20, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.ATM_GATEWAY);
        fixture.send(25, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.PAYMENT_HOST);
        fixture.send(25, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.PAYMENT_HOST);
        fixture.recv(45, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.send(50, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.recv(70, Component.ISSUER_BANK, Mti.FINANCIAL_REQUEST, null);
        fixture.sendResponse(330, Component.ISSUER_BANK, Mti.FINANCIAL_RESPONSE, "00", null);
        fixture.recvResponse(350, Component.PAYMENT_HOST, Mti.FINANCIAL_RESPONSE, "00", null);
        fixture.sendResponse(355, Component.PAYMENT_HOST, Mti.FINANCIAL_RESPONSE, "00", null);
        fixture.recvResponse(375, Component.SWITCH, Mti.FINANCIAL_RESPONSE, "00", Component.PAYMENT_HOST);
        fixture.sendResponse(380, Component.SWITCH, Mti.FINANCIAL_RESPONSE, "00", Component.ATM_GATEWAY);
        fixture.recvResponse(400, Component.ATM_GATEWAY, Mti.FINANCIAL_RESPONSE, "00", Component.SWITCH);
        fixture.dispensed(430);
        TransactionTrace trace = fixture.trace();

        assertEquals(List.of(), new RetransmissionDetector().detect(trace, TraceFixture.context(trace)));

        TransactionDiagnosis diagnosis = engine.diagnose(List.of(trace)).get(0);
        assertEquals(FindingCode.NONE, diagnosis.rootCause());
        assertEquals(Outcome.APPROVED, diagnosis.outcome());
        assertFalse(diagnosis.allFindings().stream()
                .anyMatch(finding -> finding.code() == FindingCode.RETRANSMISSION));
    }

    /**
     * The duplicate scenario records the earlier approval first. That trace's
     * root cause is {@link FindingCode#NONE}; only the later one is
     * {@link FindingCode#SUSPECTED_DUPLICATE}.
     */
    private static FindingCode expectedRoot(Scenario scenario, String key, List<String> duplicateKeys) {
        if (scenario == Scenario.DUPLICATE_TRANSACTION && key.equals(duplicateKeys.get(0))) {
            return FindingCode.NONE;
        }
        return FindingCode.valueOf(scenario.expectedRootCause());
    }

    private static void assertAccountedFor(List<String> lines, ParseResult parsed) {
        int skipped = 0;
        for (String line : lines) {
            if (line == null || line.isBlank() || line.stripLeading().startsWith("#")) {
                skipped++;
            }
        }
        assertEquals(lines.size(), parsed.events().size() + parsed.errors().size() + skipped,
                () -> parsed.errors().stream().map(ParseError::rawLine).toList().toString());
        for (ParseError error : parsed.errors()) {
            assertFalse(error.rawLine().stripLeading().startsWith("#"), error.rawLine());
            assertFalse(error.rawLine().isBlank());
        }
    }
}
