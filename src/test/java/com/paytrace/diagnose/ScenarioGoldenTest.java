package com.paytrace.diagnose;

import com.paytrace.correlate.TraceCorrelator;
import com.paytrace.domain.Component;
import com.paytrace.domain.Direction;
import com.paytrace.domain.Finding;
import com.paytrace.domain.FindingCode;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import com.paytrace.domain.Outcome;
import com.paytrace.domain.ResponseCode;
import com.paytrace.domain.TransactionDiagnosis;
import com.paytrace.domain.TransactionTrace;
import com.paytrace.ingest.KeyValueLineParser;
import com.paytrace.ingest.LogIngestionService;
import com.paytrace.ingest.ParseResult;
import com.paytrace.ingest.PipeLineParser;
import com.paytrace.simulate.Scenario;
import com.paytrace.simulate.ScenarioGenerator;
import com.paytrace.simulate.SimulationResult;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScenarioGoldenTest {

    private final ScenarioGenerator generator = new ScenarioGenerator();
    private final LogIngestionService ingestion = new LogIngestionService(List.of(
            new KeyValueLineParser(),
            new PipeLineParser()));
    private final TraceCorrelator correlator = new TraceCorrelator();
    private final DiagnosisEngine engine = new DiagnosisEngine();

    @ParameterizedTest
    @EnumSource(Scenario.class)
    void seed42(Scenario scenario) {
        assertScenario(42, scenario);
    }

    @ParameterizedTest
    @EnumSource(Scenario.class)
    void seeds1Through20(Scenario scenario) {
        for (long seed = 1; seed <= 20; seed++) {
            assertScenario(seed, scenario);
        }
    }

    private void assertScenario(long seed, Scenario scenario) {
        SimulationResult result = generator.generate(EnumSet.allOf(Scenario.class), seed);
        List<TransactionDiagnosis> diagnoses = engine.diagnose(
                correlator.correlate(ingest(result), Map.of()));

        List<TransactionDiagnosis> matched = diagnoses.stream()
                .filter(diagnosis -> result.expectedByCorrelationKey().get(diagnosis.key().toString()) == scenario)
                .sorted(Comparator.comparing(diagnosis -> diagnosis.timeline().get(0).timestamp()))
                .toList();
        assertFalse(matched.isEmpty(), () -> "seed " + seed + " " + scenario);

        if (scenario == Scenario.DUPLICATE_TRANSACTION) {
            assertDuplicate(seed, matched);
            return;
        }
        assertEquals(1, matched.size(), () -> "seed " + seed + " " + scenario);
        TransactionDiagnosis diagnosis = matched.get(0);
        assertRoot(seed, scenario, diagnosis);
        assertSummary(seed, scenario, diagnosis);
        if (scenario == Scenario.RETRY_AFTER_REVERSAL) {
            assertRetrySupport(seed, diagnosis);
        }
        assertEvidence(diagnosis);
    }

    /**
     * The duplicate rule is reported on the later trace only. The earlier
     * approval is clean; both keys still belong to this scenario.
     */
    private static void assertDuplicate(long seed, List<TransactionDiagnosis> matched) {
        assertEquals(2, matched.size(), () -> "seed " + seed);
        TransactionDiagnosis earlier = matched.get(0);
        TransactionDiagnosis later = matched.get(1);
        assertEquals(FindingCode.NONE, earlier.rootCause(), () -> "seed " + seed);
        assertEquals(Outcome.APPROVED, earlier.outcome());
        assertEquals("Transaction " + earlier.key() + " was approved and cash was dispensed.", earlier.summary());
        assertTrue(earlier.summary().contains(earlier.key().toString()));

        assertEquals(FindingCode.SUSPECTED_DUPLICATE, later.rootCause(), () -> "seed " + seed);
        assertEquals(Outcome.APPROVED, later.outcome());
        assertFalse(later.summary().isBlank());
        assertTrue(later.summary().contains(later.key().toString()), later.summary());
        assertTrue(later.summary().contains(earlier.key().toString()), later.summary());
        assertTrue(later.summary().contains("45 s apart"), later.summary());
        LogEvent request = later.timeline().stream()
                .filter(event -> event.maskedPan() != null && event.amountMinor() != null)
                .findFirst()
                .orElseThrow();
        assertTrue(later.summary().contains(request.maskedPan()), later.summary());
        assertTrue(later.summary().contains(String.format(Locale.US, "%,d", request.amountMinor())),
                later.summary());
        assertEvidence(later);
    }

    private static void assertRoot(long seed, Scenario scenario, TransactionDiagnosis diagnosis) {
        assertEquals(FindingCode.valueOf(scenario.expectedRootCause()), diagnosis.rootCause(),
                () -> "seed " + seed + " " + scenario + " " + diagnosis.summary());
        assertEquals(expectedOutcome(scenario), diagnosis.outcome(),
                () -> "seed " + seed + " " + scenario);
        assertFalse(diagnosis.summary().isBlank());
        assertTrue(diagnosis.summary().contains(diagnosis.key().toString()), diagnosis.summary());
    }

    private static void assertSummary(long seed, Scenario scenario, TransactionDiagnosis diagnosis) {
        String key = diagnosis.key().toString();
        String summary = diagnosis.summary();
        switch (scenario) {
            case HAPPY_PATH -> assertEquals(
                    "Transaction " + key + " was approved and cash was dispensed.", summary);
            case TIMEOUT_THEN_REVERSAL -> assertEquals(
                    "Transaction " + key + " failed: the issuer approved after 3,600 ms, but the ATM timed out "
                            + "at 3,000 ms and sent a reversal (0400), which was confirmed (0410). The customer "
                            + "was not debited; no cash was dispensed.",
                    summary, () -> "seed " + seed);
            case DECLINED -> {
                String rc = responseCode(diagnosis);
                String meaning = ResponseCode.fromCode(rc).orElseThrow().description();
                assertEquals("Transaction " + key + " was declined: response code " + rc + " (" + meaning + ").",
                        summary);
            }
            case MISSING_RESPONSE -> {
                LogEvent send = diagnosis.timeline().stream()
                        .filter(event -> event.component() == Component.SWITCH
                                && event.direction() == Direction.SEND
                                && event.mti() == Mti.FINANCIAL_REQUEST)
                        .findFirst()
                        .orElseThrow();
                assertEquals("Transaction " + key + " failed: the switch sent the 0200 to the payment host at "
                        + send.timestamp() + ", but the payment host never logged receiving it. "
                        + "Check the SWITCH->PAYMENT_HOST link.", summary, () -> "seed " + seed);
            }
            case RETRY_AFTER_REVERSAL -> assertEquals(
                    "Transaction " + key + " is inconsistent: a retransmitted 0200 with the same STAN reached "
                            + "the issuer 185 ms after the reversal and was approved. Funds may be held without "
                            + "cash dispensed; manual check required.",
                    summary, () -> "seed " + seed);
            case SLOW_ISSUER -> assertEquals(
                    "Transaction " + key + " was approved, but the issuer took 2,200 ms of the 2,370 ms total "
                            + "(92%).",
                    summary, () -> "seed " + seed);
            case ISSUER_UNAVAILABLE -> assertEquals(
                    "Transaction " + key + " failed: response code 91 (Issuer or switch inoperative).", summary);
            case DUPLICATE_TRANSACTION -> {
                // handled in assertDuplicate
            }
        }
    }

    /**
     * Supporting findings on the inconsistent retry must not claim a final
     * money state. The retransmission is one finding for every hop that
     * logged the second {@code 0200}.
     */
    private static void assertRetrySupport(long seed, TransactionDiagnosis diagnosis) {
        String key = diagnosis.key().toString();
        List<Finding> support = diagnosis.supportingFindings();
        assertEquals(
                List.of(FindingCode.LATE_RESPONSE_REVERSED, FindingCode.RETRANSMISSION, FindingCode.SLOW_COMPONENT),
                support.stream().map(Finding::code).toList(),
                () -> "seed " + seed);
        assertEquals("Transaction " + key + ": the issuer approved after 3,345 ms, but the ATM timed out "
                        + "at 3,000 ms and sent a reversal (0400), which was confirmed (0410).",
                support.get(0).message(), () -> "seed " + seed);
        assertEquals("Transaction " + key + " was retransmitted: the switch, the payment host and the issuer "
                        + "each logged the 0200 2 times for the same STAN.",
                support.get(1).message(), () -> "seed " + seed);
        assertEquals(6, support.get(1).evidence().size(), () -> "seed " + seed);
        assertEquals("Transaction " + key + ": the issuer took 3,275 ms of the 3,415 ms total (95%).",
                support.get(2).message(), () -> "seed " + seed);
        for (Finding finding : support) {
            assertFalse(finding.message().contains("was not debited"), finding.message());
            assertFalse(finding.message().contains("was approved"), finding.message());
            assertFalse(finding.message().contains("No cash was dispensed"), finding.message());
        }
    }

    private static Outcome expectedOutcome(Scenario scenario) {
        return switch (scenario) {
            case HAPPY_PATH, SLOW_ISSUER, DUPLICATE_TRANSACTION -> Outcome.APPROVED;
            case DECLINED -> Outcome.DECLINED;
            case RETRY_AFTER_REVERSAL -> Outcome.INCONSISTENT;
            case TIMEOUT_THEN_REVERSAL, MISSING_RESPONSE, ISSUER_UNAVAILABLE -> Outcome.FAILED;
        };
    }

    private static String responseCode(TransactionDiagnosis diagnosis) {
        return diagnosis.timeline().stream()
                .filter(event -> event.component() == Component.ATM_GATEWAY
                        && event.direction() == Direction.RECV
                        && event.mti() == Mti.FINANCIAL_RESPONSE)
                .map(LogEvent::responseCode)
                .findFirst()
                .orElseThrow();
    }

    private static void assertEvidence(TransactionDiagnosis diagnosis) {
        for (Finding finding : diagnosis.supportingFindings()) {
            assertFalse(finding.evidence().isEmpty(), finding::toString);
            for (LogEvent event : finding.evidence()) {
                assertFalse(event.sourceFile().isBlank());
                assertTrue(event.lineNumber() >= 1);
            }
        }
    }

    private List<LogEvent> ingest(SimulationResult result) {
        List<LogEvent> events = new ArrayList<>();
        for (Component component : Component.values()) {
            ParseResult parsed = ingestion.ingest(
                    component.name() + ".log",
                    result.linesByComponent().get(component));
            assertEquals(List.of(), parsed.errors(), parsed.errors()::toString);
            events.addAll(parsed.events());
        }
        return events;
    }
}
