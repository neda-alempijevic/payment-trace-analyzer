package com.paytrace.correlate;

import com.paytrace.domain.Component;
import com.paytrace.domain.CorrelationKey;
import com.paytrace.domain.Direction;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import com.paytrace.domain.TransactionTrace;
import com.paytrace.ingest.KeyValueLineParser;
import com.paytrace.ingest.LogIngestionService;
import com.paytrace.ingest.ParseError;
import com.paytrace.ingest.ParseResult;
import com.paytrace.ingest.PipeLineParser;
import com.paytrace.simulate.Scenario;
import com.paytrace.simulate.ScenarioGenerator;
import com.paytrace.simulate.SimulationResult;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraceCorrelatorTest {

    private final ScenarioGenerator generator = new ScenarioGenerator();
    private final LogIngestionService ingestion = new LogIngestionService(List.of(
            new KeyValueLineParser(),
            new PipeLineParser()));
    private final TraceCorrelator correlator = new TraceCorrelator();

    @Test
    void shuffledEventsFromTwoKeysBecomeTwoSortedTraces() {
        CorrelationKey earlier = new CorrelationKey("ATM00417", "100001", "1218080000");
        CorrelationKey later = new CorrelationKey("ATM00418", "100002", "1218080500");
        Instant start = Instant.parse("2026-12-18T08:00:00Z");
        Instant second = start.plusSeconds(5);

        List<LogEvent> events = List.of(
                hop(start.plusMillis(30), Component.ISSUER_BANK, Direction.RECV, Mti.FINANCIAL_REQUEST, earlier, 4),
                hop(start.plusMillis(10), Component.SWITCH, Direction.RECV, Mti.FINANCIAL_REQUEST, earlier, 2),
                hop(start, Component.ATM_GATEWAY, Direction.SEND, Mti.FINANCIAL_REQUEST, earlier, 2),
                hop(start.plusMillis(20), Component.PAYMENT_HOST, Direction.RECV, Mti.FINANCIAL_REQUEST, earlier, 3),
                local(start.plusMillis(40), earlier, 5),
                hop(second.plusMillis(15), Component.SWITCH, Direction.SEND, Mti.FINANCIAL_REQUEST, later, 3),
                hop(second, Component.ATM_GATEWAY, Direction.SEND, Mti.FINANCIAL_REQUEST, later, 8),
                hop(second.plusMillis(15), Component.ATM_GATEWAY, Direction.RECV, Mti.FINANCIAL_RESPONSE, later, 9));

        List<LogEvent> left = new ArrayList<>(events);
        List<LogEvent> right = new ArrayList<>(events);
        Collections.shuffle(left, new Random(1));
        Collections.shuffle(right, new Random(2));

        List<TransactionTrace> traces = correlator.correlate(left, Map.of());
        assertEquals(traces, correlator.correlate(right, Map.of()));
        assertEquals(2, traces.size());
        assertEquals(earlier, traces.get(0).key());
        assertEquals(later, traces.get(1).key());
        assertTimeline(traces.get(0));
        assertTimeline(traces.get(1));

        TransactionTrace first = traces.get(0);
        assertEquals(5, first.events().size());
        assertEquals(first.events().get(1),
                first.first(Component.SWITCH, Direction.RECV, Mti.FINANCIAL_REQUEST).orElseThrow());
        assertEquals(1, first.all(Component.SWITCH, Direction.RECV, Mti.FINANCIAL_REQUEST).size());
        assertTrue(first.has(Component.PAYMENT_HOST, Direction.RECV, Mti.FINANCIAL_REQUEST));
        assertFalse(first.has(Component.ISSUER_BANK, Direction.SEND, Mti.FINANCIAL_RESPONSE));
        assertEquals("TIMEOUT", first.firstLocal(Component.ATM_GATEWAY, "TIMEOUT").orElseThrow().eventType());
        assertTrue(first.firstLocal(Component.ATM_GATEWAY, "DISPENSED").isEmpty());
        assertEquals(Duration.ofMillis(40), first.totalDuration());
        assertEquals(EnumSet.allOf(Component.class), first.components());
        assertThrows(UnsupportedOperationException.class, () -> first.events().clear());

        assertEquals(List.of(Component.ATM_GATEWAY, Component.ATM_GATEWAY, Component.SWITCH),
                traces.get(1).events().stream().map(LogEvent::component).toList());
    }

    @Test
    void paymentHostLogged40msAheadIsPutBackInOrder() {
        SimulationResult skewed = generator.generate(
                Set.of(Scenario.HAPPY_PATH),
                42,
                Map.of(Component.PAYMENT_HOST, Duration.ofMillis(40)));
        List<LogEvent> events = ingest(skewed);

        TransactionTrace corrected = correlator.correlate(
                events, Map.of(Component.PAYMENT_HOST, Duration.ofMillis(40))).get(0);
        TransactionTrace raw = correlator.correlate(events, Map.of()).get(0);

        assertRequestLeg(corrected);
        assertTrue(index(corrected, Component.SWITCH, Direction.SEND, Mti.FINANCIAL_REQUEST)
                < index(corrected, Component.PAYMENT_HOST, Direction.RECV, Mti.FINANCIAL_REQUEST));
        assertTrue(index(raw, Component.ISSUER_BANK, Direction.RECV, Mti.FINANCIAL_REQUEST)
                        < index(raw, Component.PAYMENT_HOST, Direction.RECV, Mti.FINANCIAL_REQUEST),
                () -> "without the offset the host clock is ahead of the chain:\n" + describe(raw));
    }

    @Test
    void identicalTimestampsFollowChainOrderThenLineNumber() {
        CorrelationKey key = new CorrelationKey("ATM00417", "100003", "1218080001");
        Instant timestamp = Instant.parse("2026-12-18T08:00:01Z");
        List<LogEvent> issuerFirst = List.of(
                hop(timestamp, Component.ISSUER_BANK, Direction.RECV, Mti.FINANCIAL_REQUEST, key, 1),
                hop(timestamp, Component.PAYMENT_HOST, Direction.RECV, Mti.FINANCIAL_REQUEST, key, 1),
                hop(timestamp, Component.SWITCH, Direction.SEND, Mti.FINANCIAL_REQUEST, key, 9),
                hop(timestamp, Component.SWITCH, Direction.RECV, Mti.FINANCIAL_REQUEST, key, 3),
                hop(timestamp, Component.ATM_GATEWAY, Direction.SEND, Mti.FINANCIAL_REQUEST, key, 40));
        List<LogEvent> rotated = new ArrayList<>(issuerFirst);
        Collections.rotate(rotated, 2);

        List<Component> chain = List.of(
                Component.ATM_GATEWAY,
                Component.SWITCH,
                Component.SWITCH,
                Component.PAYMENT_HOST,
                Component.ISSUER_BANK);
        for (List<LogEvent> input : List.of(issuerFirst, rotated)) {
            TransactionTrace trace = correlator.correlate(input, Map.of()).get(0);
            assertEquals(chain, trace.events().stream().map(LogEvent::component).toList());
            assertEquals(List.of(3, 9), switchLines(trace));
        }
    }

    @Test
    void slowIssuerProcessingIsAbout2200Milliseconds() {
        SimulationResult result = generator.generate(EnumSet.allOf(Scenario.class), 42);
        TransactionTrace trace = traceFor(result, Scenario.SLOW_ISSUER);

        assertEquals(List.of(
                new HopLatency(Component.SWITCH, Mti.FINANCIAL_REQUEST, Duration.ofMillis(5)),
                new HopLatency(Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, Duration.ofMillis(5)),
                new HopLatency(Component.ISSUER_BANK, Mti.FINANCIAL_REQUEST, Duration.ofMillis(2_200))
        ), correlator.latencies(trace));
        assertTrue(trace.totalDuration().toMillis() > 2_200);
        assertTrue(trace.totalDuration().toMillis() < 3_000, trace.totalDuration()::toString);
        assertEquals(EnumSet.allOf(Component.class), trace.components());
    }

    @Test
    void everySimulatedKeyBecomesOneTrace() {
        SimulationResult result = generator.generate(EnumSet.allOf(Scenario.class), 42);
        List<LogEvent> events = ingest(result);
        List<TransactionTrace> traces = correlator.correlate(events, Map.of());

        assertEquals(List.copyOf(result.expectedByCorrelationKey().keySet()),
                traces.stream().map(trace -> trace.key().toString()).toList());
        assertEquals(2, result.expectedByCorrelationKey().values().stream()
                .filter(scenario -> scenario == Scenario.DUPLICATE_TRANSACTION)
                .count());
        assertEquals(events.size(), traces.stream().mapToInt(trace -> trace.events().size()).sum());
        traces.forEach(TraceCorrelatorTest::assertTimeline);
    }

    private TransactionTrace traceFor(SimulationResult result, Scenario scenario) {
        String key = result.expectedByCorrelationKey().entrySet().stream()
                .filter(entry -> entry.getValue() == scenario)
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow();
        return correlator.correlate(ingest(result), Map.of()).stream()
                .filter(trace -> trace.key().toString().equals(key))
                .findFirst()
                .orElseThrow();
    }

    private List<LogEvent> ingest(SimulationResult result) {
        List<LogEvent> events = new ArrayList<>();
        List<ParseError> errors = new ArrayList<>();
        for (Component component : Component.values()) {
            ParseResult parsed = ingestion.ingest(
                    component.name() + ".log",
                    result.linesByComponent().get(component));
            errors.addAll(parsed.errors());
            events.addAll(parsed.events());
        }
        assertEquals(List.of(), errors);
        return events;
    }

    private static void assertRequestLeg(TransactionTrace trace) {
        assertEquals(0, index(trace, Component.ATM_GATEWAY, Direction.SEND, Mti.FINANCIAL_REQUEST));
        assertEquals(1, index(trace, Component.SWITCH, Direction.RECV, Mti.FINANCIAL_REQUEST));
        assertEquals(2, index(trace, Component.SWITCH, Direction.SEND, Mti.FINANCIAL_REQUEST));
        assertEquals(3, index(trace, Component.PAYMENT_HOST, Direction.RECV, Mti.FINANCIAL_REQUEST));
        assertEquals(4, index(trace, Component.PAYMENT_HOST, Direction.SEND, Mti.FINANCIAL_REQUEST));
        assertEquals(5, index(trace, Component.ISSUER_BANK, Direction.RECV, Mti.FINANCIAL_REQUEST));
    }

    private static int index(TransactionTrace trace, Component component, Direction direction, Mti mti) {
        List<LogEvent> events = trace.events();
        for (int i = 0; i < events.size(); i++) {
            LogEvent event = events.get(i);
            if (event.component() == component && event.direction() == direction && event.mti() == mti) {
                return i;
            }
        }
        throw new AssertionError(component + " " + direction + " " + mti + " missing from\n" + describe(trace));
    }

    private static void assertTimeline(TransactionTrace trace) {
        List<LogEvent> events = trace.events();
        for (int i = 1; i < events.size(); i++) {
            LogEvent earlier = events.get(i - 1);
            LogEvent later = events.get(i);
            int byTime = earlier.timestamp().compareTo(later.timestamp());
            assertTrue(byTime <= 0, () -> earlier + " then " + later);
            if (byTime < 0) {
                continue;
            }
            int byComponent = earlier.component().compareTo(later.component());
            assertTrue(byComponent <= 0, () -> earlier + " then " + later);
            if (byComponent < 0) {
                continue;
            }
            assertTrue(earlier.lineNumber() <= later.lineNumber(), () -> earlier + " then " + later);
        }
    }

    private static List<Integer> switchLines(TransactionTrace trace) {
        return trace.events().stream()
                .filter(event -> event.component() == Component.SWITCH)
                .map(LogEvent::lineNumber)
                .toList();
    }

    private static String describe(TransactionTrace trace) {
        StringBuilder text = new StringBuilder();
        for (LogEvent event : trace.events()) {
            text.append(event.timestamp())
                    .append(' ')
                    .append(event.component())
                    .append(' ')
                    .append(event.direction())
                    .append(' ')
                    .append(event.mti())
                    .append('\n');
        }
        return text.toString();
    }

    private static LogEvent hop(Instant timestamp, Component component, Direction direction, Mti mti,
                                CorrelationKey key, int lineNumber) {
        return new LogEvent(
                timestamp,
                component,
                direction,
                direction.name(),
                mti,
                key,
                "123456789012",
                mti.isResponse() ? "00" : null,
                mti.isRequest() ? 100_000L : null,
                mti.isRequest() ? "990000******1234" : null,
                null,
                null,
                component.name() + ".log",
                lineNumber);
    }

    private static LogEvent local(Instant timestamp, CorrelationKey key, int lineNumber) {
        return new LogEvent(
                timestamp,
                Component.ATM_GATEWAY,
                Direction.LOCAL,
                "TIMEOUT",
                null,
                key,
                "123456789012",
                null,
                null,
                null,
                null,
                3_000L,
                "ATM_GATEWAY.log",
                lineNumber);
    }
}
