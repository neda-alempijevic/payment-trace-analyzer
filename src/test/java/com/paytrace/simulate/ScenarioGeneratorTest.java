package com.paytrace.simulate;

import com.paytrace.domain.Component;
import com.paytrace.domain.CorrelationKey;
import com.paytrace.domain.Direction;
import com.paytrace.domain.FindingCode;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import com.paytrace.ingest.KeyValueLineParser;
import com.paytrace.ingest.LogIngestionService;
import com.paytrace.ingest.ParseResult;
import com.paytrace.ingest.PipeLineParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScenarioGeneratorTest {

    private static final Pattern UNMASKED_PAN = Pattern.compile("(?<!\\d)(?:\\d[ -]?){13,19}(?!\\d)");
    private static final Pattern MASKED_PAN = Pattern.compile("\\d{6}\\*{6}\\d{4}");
    private static final Set<String> BUSINESS_CODES = Set.of("05", "14", "51", "61");

    private final ScenarioGenerator generator = new ScenarioGenerator();
    private final LogIngestionService ingestion = new LogIngestionService(List.of(
            new KeyValueLineParser(),
            new PipeLineParser()));

    @Test
    void sameSeedProducesIdenticalLines() {
        Set<Scenario> firstOrder = EnumSet.allOf(Scenario.class);
        Set<Scenario> secondOrder = new HashSet<>(List.of(
                Scenario.ISSUER_UNAVAILABLE,
                Scenario.HAPPY_PATH,
                Scenario.DUPLICATE_TRANSACTION,
                Scenario.DECLINED,
                Scenario.SLOW_ISSUER,
                Scenario.MISSING_RESPONSE,
                Scenario.RETRY_AFTER_REVERSAL,
                Scenario.TIMEOUT_THEN_REVERSAL));

        SimulationResult first = generator.generate(firstOrder, 42);
        SimulationResult second = generator.generate(secondOrder, 42);

        assertEquals(first.linesByComponent(), second.linesByComponent());
        assertEquals(first.expectedByCorrelationKey(), second.expectedByCorrelationKey());
        assertEquals(generator.generate(firstOrder, 42, Map.of()).linesByComponent(), first.linesByComponent());
    }

    @Test
    void differentSeedProducesDifferentStans() {
        SimulationResult first = generator.generate(EnumSet.allOf(Scenario.class), 42);
        SimulationResult second = generator.generate(EnumSet.allOf(Scenario.class), 99);

        assertFalse(first.linesByComponent().equals(second.linesByComponent()));
        Set<String> firstStans = stans(first);
        Set<String> secondStans = stans(second);
        assertEquals(first.expectedByCorrelationKey().size(), firstStans.size());
        assertFalse(firstStans.equals(secondStans));
    }

    @Test
    void everyComponentLogStartsWithSimulatedHeader() {
        SimulationResult result = all(42);

        for (Component component : Component.values()) {
            List<String> lines = result.linesByComponent().get(component);
            assertFalse(lines.isEmpty(), component.name());
            assertEquals(ScenarioGenerator.HEADER, lines.get(0), component.name());
        }
    }

    @Test
    void everyGeneratedLineParsesWithNoErrors() {
        SimulationResult result = all(42);

        for (Component component : Component.values()) {
            List<String> lines = result.linesByComponent().get(component);
            ParseResult parsed = ingest(component, lines);
            assertEquals(0, parsed.errors().size(), parsed.errors()::toString);
            long dataLines = lines.stream()
                    .filter(line -> !line.isBlank() && !line.stripLeading().startsWith("#"))
                    .count();
            assertEquals(dataLines, parsed.events().size(), component.name());
        }
    }

    @Test
    void noLineContainsAnUnmaskedPan() {
        SimulationResult result = all(42);
        boolean sawAmount = false;

        for (List<String> lines : result.linesByComponent().values()) {
            for (String line : lines) {
                assertFalse(UNMASKED_PAN.matcher(line).find(), line);
                if (line.contains("amount=")) {
                    sawAmount = true;
                    assertTrue(line.contains("cur=941"), line);
                    assertTrue(MASKED_PAN.matcher(line).find(), line);
                }
            }
        }
        assertTrue(sawAmount);

        for (Component component : Component.values()) {
            for (LogEvent event : ingest(component, result.linesByComponent().get(component)).events()) {
                if (event.maskedPan() != null) {
                    assertTrue(MASKED_PAN.matcher(event.maskedPan()).matches(), event.maskedPan());
                }
            }
        }
    }

    @Test
    void rootCauseCodesMatchTheScenarioList() {
        assertEquals("NONE", Scenario.HAPPY_PATH.expectedRootCause());
        assertEquals("LATE_RESPONSE_REVERSED", Scenario.TIMEOUT_THEN_REVERSAL.expectedRootCause());
        assertEquals("BUSINESS_DECLINE", Scenario.DECLINED.expectedRootCause());
        assertEquals("LOST_BETWEEN_HOPS", Scenario.MISSING_RESPONSE.expectedRootCause());
        assertEquals("PROCESSED_AFTER_REVERSAL", Scenario.RETRY_AFTER_REVERSAL.expectedRootCause());
        assertEquals("SLOW_COMPONENT", Scenario.SLOW_ISSUER.expectedRootCause());
        assertEquals("SUSPECTED_DUPLICATE", Scenario.DUPLICATE_TRANSACTION.expectedRootCause());
        assertEquals("TECHNICAL_DECLINE", Scenario.ISSUER_UNAVAILABLE.expectedRootCause());
        for (Scenario scenario : Scenario.values()) {
            assertFalse(scenario.description().isBlank());
            assertEquals(scenario.expectedRootCause(), FindingCode.valueOf(scenario.expectedRootCause()).name());
        }
    }

    @Test
    void transactionsUseDistinctStansAndTerminalsFromAtm00417() {
        SimulationResult result = all(42);
        String happy = onlyKey(result, Scenario.HAPPY_PATH);
        assertTrue(happy.startsWith("ATM00417-"), happy);

        Set<String> terminals = new HashSet<>();
        Set<String> stans = new HashSet<>();
        for (Scenario scenario : Scenario.values()) {
            if (scenario == Scenario.DUPLICATE_TRANSACTION) {
                continue;
            }
            CorrelationKey key = CorrelationKey.parse(onlyKey(result, scenario));
            assertTrue(terminals.add(key.terminalId()), key.terminalId());
            assertTrue(stans.add(key.stan()), key.stan());
            assertTrue(key.terminalId().matches("ATM\\d{5}"));
        }

        List<CorrelationKey> duplicates = keys(result, Scenario.DUPLICATE_TRANSACTION);
        assertEquals(2, duplicates.size());
        assertEquals(duplicates.get(0).terminalId(), duplicates.get(1).terminalId());
        assertFalse(duplicates.get(0).stan().equals(duplicates.get(1).stan()));
        assertFalse(terminals.contains(duplicates.get(0).terminalId()));
        assertEquals(result.expectedByCorrelationKey().size(), stans.size() + 2);
    }

    @Test
    void happyPathApprovesAndDispensesInAbout400ms() {
        SimulationResult result = all(42);
        CorrelationKey key = CorrelationKey.parse(onlyKey(result, Scenario.HAPPY_PATH));
        List<LogEvent> atm = forKey(events(result, Component.ATM_GATEWAY), key);

        LogEvent send = one(atm, Direction.SEND, Mti.FINANCIAL_REQUEST);
        LogEvent recv = one(atm, Direction.RECV, Mti.FINANCIAL_RESPONSE);
        long roundTrip = Duration.between(send.timestamp(), recv.timestamp()).toMillis();

        assertEquals("00", recv.responseCode());
        assertTrue(roundTrip >= 350 && roundTrip <= 500, "round trip " + roundTrip);
        assertTrue(atm.stream().anyMatch(event -> "DISPENSED".equals(event.eventType())));
        assertTrue(atm.stream().noneMatch(event -> "TIMEOUT".equals(event.eventType())));
    }

    @Test
    void timeoutThenReversalArrivesLate() {
        SimulationResult result = all(42);
        CorrelationKey key = CorrelationKey.parse(onlyKey(result, Scenario.TIMEOUT_THEN_REVERSAL));
        List<LogEvent> atm = forKey(events(result, Component.ATM_GATEWAY), key);
        List<LogEvent> issuer = forKey(events(result, Component.ISSUER_BANK), key);

        LogEvent send = one(atm, Direction.SEND, Mti.FINANCIAL_REQUEST);
        LogEvent timeout = atm.stream()
                .filter(event -> "TIMEOUT".equals(event.eventType()))
                .findFirst()
                .orElseThrow();
        LogEvent late = issuer.stream()
                .filter(event -> event.direction() == Direction.SEND && event.mti() == Mti.FINANCIAL_RESPONSE)
                .findFirst()
                .orElseThrow();

        assertEquals(3_000L, timeout.waitedMs());
        assertTrue(atm.stream().anyMatch(event -> event.mti() == Mti.REVERSAL_REQUEST
                && event.direction() == Direction.SEND));
        assertTrue(atm.stream().anyMatch(event -> "REVERSAL_SENT".equals(event.eventType())));
        assertTrue(issuer.stream().anyMatch(event -> event.mti() == Mti.REVERSAL_RESPONSE));
        assertEquals("00", late.responseCode());
        long approval = Duration.between(send.timestamp(), late.timestamp()).toMillis();
        assertTrue(approval >= 3_400 && approval <= 3_900, "late approval " + approval);
        assertTrue(late.timestamp().isAfter(timeout.timestamp()));
        assertTrue(atm.stream().noneMatch(event -> "DISPENSED".equals(event.eventType())));
    }

    @Test
    void declinedUsesABusinessResponseCode() {
        Set<String> seen = new HashSet<>();
        for (long seed = 1; seed <= 40; seed++) {
            SimulationResult result = generator.generate(Set.of(Scenario.DECLINED), seed);
            CorrelationKey key = CorrelationKey.parse(onlyKey(result, Scenario.DECLINED));
            List<LogEvent> atm = forKey(events(result, Component.ATM_GATEWAY), key);
            String code = one(atm, Direction.RECV, Mti.FINANCIAL_RESPONSE).responseCode();
            assertTrue(BUSINESS_CODES.contains(code), code);
            assertTrue(atm.stream().noneMatch(event -> "DISPENSED".equals(event.eventType())));
            seen.add(code);
        }
        assertTrue(seen.size() > 1, seen::toString);
    }

    @Test
    void missingResponseHasNoPaymentHostRecv() {
        SimulationResult result = all(42);
        CorrelationKey key = CorrelationKey.parse(onlyKey(result, Scenario.MISSING_RESPONSE));
        List<LogEvent> host = forKey(events(result, Component.PAYMENT_HOST), key);
        List<LogEvent> atm = forKey(events(result, Component.ATM_GATEWAY), key);
        List<LogEvent> sw = forKey(events(result, Component.SWITCH), key);

        assertTrue(host.stream().noneMatch(event -> event.direction() == Direction.RECV));
        assertTrue(host.isEmpty());
        assertEquals(3_000L, atm.stream()
                .filter(event -> "TIMEOUT".equals(event.eventType()))
                .findFirst()
                .orElseThrow()
                .waitedMs());
        assertTrue(atm.stream().anyMatch(event -> event.direction() == Direction.SEND
                && event.mti() == Mti.REVERSAL_REQUEST));
        assertTrue(sw.stream().anyMatch(event -> event.direction() == Direction.SEND
                && event.mti() == Mti.FINANCIAL_REQUEST
                && event.peer() == Component.PAYMENT_HOST));
    }

    @Test
    void retryAfterReversalSendsTheSameRequestTwice() {
        SimulationResult result = all(42);
        CorrelationKey key = CorrelationKey.parse(onlyKey(result, Scenario.RETRY_AFTER_REVERSAL));
        List<LogEvent> sw = forKey(events(result, Component.SWITCH), key);
        List<LogEvent> sends = sw.stream()
                .filter(event -> event.direction() == Direction.SEND && event.mti() == Mti.FINANCIAL_REQUEST)
                .toList();

        assertEquals(2, sends.size());
        assertEquals(sends.get(0).key(), sends.get(1).key());
        assertTrue(sends.get(0).timestamp().isBefore(sends.get(1).timestamp()));
        assertTrue(sw.stream().anyMatch(event -> event.direction() == Direction.SEND
                && event.mti() == Mti.REVERSAL_REQUEST
                && event.timestamp().isBefore(sends.get(1).timestamp())));

        List<LogEvent> host = forKey(events(result, Component.PAYMENT_HOST), key);
        assertTrue(host.stream().anyMatch(event -> event.direction() == Direction.RECV
                && event.mti() == Mti.FINANCIAL_REQUEST));
        assertTrue(host.stream().anyMatch(event -> event.mti() == Mti.FINANCIAL_RESPONSE
                && "00".equals(event.responseCode())));
    }

    @Test
    void slowIssuerFinishesInsideTheAtmWait() {
        SimulationResult result = all(42);
        CorrelationKey key = CorrelationKey.parse(onlyKey(result, Scenario.SLOW_ISSUER));
        List<LogEvent> atm = forKey(events(result, Component.ATM_GATEWAY), key);
        List<LogEvent> issuer = forKey(events(result, Component.ISSUER_BANK), key);

        LogEvent atmSend = one(atm, Direction.SEND, Mti.FINANCIAL_REQUEST);
        LogEvent atmRecv = one(atm, Direction.RECV, Mti.FINANCIAL_RESPONSE);
        LogEvent issuerRecv = one(issuer, Direction.RECV, Mti.FINANCIAL_REQUEST);
        LogEvent issuerSend = one(issuer, Direction.SEND, Mti.FINANCIAL_RESPONSE);
        long think = Duration.between(issuerRecv.timestamp(), issuerSend.timestamp()).toMillis();
        long total = Duration.between(atmSend.timestamp(), atmRecv.timestamp()).toMillis();

        assertTrue(think >= 2_000 && think <= 2_500, "issuer think " + think);
        assertTrue(total < 3_000, "total " + total);
        assertEquals("00", atmRecv.responseCode());
        assertTrue(atm.stream().anyMatch(event -> "DISPENSED".equals(event.eventType())));
        assertTrue(atm.stream().noneMatch(event -> "TIMEOUT".equals(event.eventType())));
    }

    @Test
    void duplicateTransactionSharesPanAmountAndTerminal() {
        SimulationResult result = all(42);
        List<CorrelationKey> keys = keys(result, Scenario.DUPLICATE_TRANSACTION);
        assertEquals(2, keys.size());

        List<LogEvent> atm = events(result, Component.ATM_GATEWAY);
        LogEvent first = send(atm, keys.get(0));
        LogEvent second = send(atm, keys.get(1));

        assertEquals(first.key().terminalId(), second.key().terminalId());
        assertFalse(first.key().stan().equals(second.key().stan()));
        assertEquals(first.maskedPan(), second.maskedPan());
        assertEquals(first.amountMinor(), second.amountMinor());
        assertTrue(MASKED_PAN.matcher(first.maskedPan()).matches());
        long gap = Math.abs(Duration.between(first.timestamp(), second.timestamp()).toSeconds());
        assertTrue(gap > 0 && gap <= 60, "gap " + gap);

        for (CorrelationKey key : keys) {
            LogEvent response = one(forKey(atm, key), Direction.RECV, Mti.FINANCIAL_RESPONSE);
            assertEquals("00", response.responseCode());
        }
    }

    @Test
    void issuerUnavailableHasNoIssuerLines() {
        SimulationResult alone = generator.generate(Set.of(Scenario.ISSUER_UNAVAILABLE), 42);
        assertEquals(List.of(ScenarioGenerator.HEADER),
                alone.linesByComponent().get(Component.ISSUER_BANK));
        assertEquals(0, events(alone, Component.ISSUER_BANK).size());
        assertEquals(0, events(alone, Component.PAYMENT_HOST).size());

        CorrelationKey key = CorrelationKey.parse(onlyKey(alone, Scenario.ISSUER_UNAVAILABLE));
        List<LogEvent> sw = forKey(events(alone, Component.SWITCH), key);
        LogEvent decline = sw.stream()
                .filter(event -> event.direction() == Direction.SEND && event.mti() == Mti.FINANCIAL_RESPONSE)
                .findFirst()
                .orElseThrow();
        assertEquals("91", decline.responseCode());
        assertTrue(sw.stream().noneMatch(event -> event.mti() == Mti.FINANCIAL_REQUEST
                && event.direction() == Direction.SEND));

        SimulationResult mixed = all(42);
        CorrelationKey mixedKey = CorrelationKey.parse(onlyKey(mixed, Scenario.ISSUER_UNAVAILABLE));
        assertTrue(forKey(events(mixed, Component.ISSUER_BANK), mixedKey).isEmpty());
    }

    @Test
    void clockSkewShiftsOnlyTheNamedComponent() {
        Set<Scenario> scenarios = Set.of(Scenario.HAPPY_PATH);
        SimulationResult plain = generator.generate(scenarios, 7);
        SimulationResult skewed = generator.generate(
                scenarios, 7, Map.of(Component.PAYMENT_HOST, Duration.ofMillis(40)));

        assertEquals(plain.expectedByCorrelationKey(), skewed.expectedByCorrelationKey());
        assertEquals(plain.linesByComponent().get(Component.ATM_GATEWAY),
                skewed.linesByComponent().get(Component.ATM_GATEWAY));
        assertEquals(plain.linesByComponent().get(Component.SWITCH),
                skewed.linesByComponent().get(Component.SWITCH));
        assertEquals(plain.linesByComponent().get(Component.ISSUER_BANK),
                skewed.linesByComponent().get(Component.ISSUER_BANK));

        List<LogEvent> plainHost = events(plain, Component.PAYMENT_HOST);
        List<LogEvent> skewedHost = events(skewed, Component.PAYMENT_HOST);
        assertEquals(plainHost.size(), skewedHost.size());
        for (int i = 0; i < plainHost.size(); i++) {
            assertEquals(40, Duration.between(
                    plainHost.get(i).timestamp(), skewedHost.get(i).timestamp()).toMillis());
        }
    }

    @Test
    void writerEmitsOneFilePerComponent() throws IOException {
        SimulationResult result = generator.generate(EnumSet.allOf(Scenario.class), 42);
        Path directory = Files.createTempDirectory("paytrace-sim");
        try {
            new SimulatedLogWriter().write(result, directory.resolve("nested"));
            for (Component component : Component.values()) {
                Path file = directory.resolve("nested").resolve(component.name() + ".log");
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                assertEquals(ScenarioGenerator.HEADER, lines.get(0));
                assertEquals(result.linesByComponent().get(component), lines);
                ParseResult parsed = ingestion.ingest(file);
                assertEquals(0, parsed.errors().size(), parsed.errors()::toString);
            }
        } finally {
            deleteRecursively(directory);
        }
    }

    @Test
    void committedSamplesMatchSeed42() throws IOException {
        SimulationResult generated = all(42);
        Path samples = Path.of("samples");
        for (Component component : Component.values()) {
            List<String> onDisk = Files.readAllLines(
                    samples.resolve(component.name() + ".log"), StandardCharsets.UTF_8);
            assertEquals(generated.linesByComponent().get(component), onDisk, component.name());
        }
    }

    private SimulationResult all(long seed) {
        return generator.generate(EnumSet.allOf(Scenario.class), seed);
    }

    private ParseResult ingest(Component component, List<String> lines) {
        return ingestion.ingest(component.name() + ".log", lines);
    }

    private List<LogEvent> events(SimulationResult result, Component component) {
        ParseResult parsed = ingest(component, result.linesByComponent().get(component));
        assertEquals(0, parsed.errors().size(), parsed.errors()::toString);
        return parsed.events();
    }

    private static List<LogEvent> forKey(List<LogEvent> events, CorrelationKey key) {
        return events.stream().filter(event -> event.key().equals(key)).toList();
    }

    private static LogEvent one(List<LogEvent> events, Direction direction, Mti mti) {
        List<LogEvent> matched = events.stream()
                .filter(event -> event.direction() == direction && event.mti() == mti)
                .toList();
        assertEquals(1, matched.size(), direction + " " + mti);
        return matched.get(0);
    }

    private static LogEvent send(List<LogEvent> events, CorrelationKey key) {
        return one(forKey(events, key), Direction.SEND, Mti.FINANCIAL_REQUEST);
    }

    private static String onlyKey(SimulationResult result, Scenario scenario) {
        List<String> keys = result.expectedByCorrelationKey().entrySet().stream()
                .filter(entry -> entry.getValue() == scenario)
                .map(Map.Entry::getKey)
                .toList();
        assertEquals(1, keys.size(), scenario.name());
        return keys.get(0);
    }

    private static List<CorrelationKey> keys(SimulationResult result, Scenario scenario) {
        return result.expectedByCorrelationKey().entrySet().stream()
                .filter(entry -> entry.getValue() == scenario)
                .map(entry -> CorrelationKey.parse(entry.getKey()))
                .toList();
    }

    private static Set<String> stans(SimulationResult result) {
        Set<String> stans = new HashSet<>();
        for (String key : result.expectedByCorrelationKey().keySet()) {
            stans.add(CorrelationKey.parse(key).stan());
        }
        return stans;
    }

    private static void deleteRecursively(Path directory) throws IOException {
        try (Stream<Path> walk = Files.walk(directory)) {
            List<Path> paths = new ArrayList<>();
            walk.forEach(paths::add);
            paths.sort(Comparator.reverseOrder());
            for (Path path : paths) {
                Files.deleteIfExists(path);
            }
        }
    }
}
