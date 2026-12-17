package com.paytrace.ingest;

import com.paytrace.domain.Component;
import com.paytrace.domain.CorrelationKey;
import com.paytrace.domain.Direction;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PipeLineParserTest {

    private static final String RECV = "2026-12-18 09:14:03.150|PAYMENT_HOST|RECV|0200|"
            + "ATM00417|000123|1218091403|635209000123||500000";

    private static final String SEND = "2026-12-18 09:14:03.480|ISSUER_BANK|SEND|0210|"
            + "ATM00417|000123|1218091403|635209000123|00|500000";

    private final PipeLineParser parser = new PipeLineParser();

    @Test
    void recv0200WithEmptyResponseCode() {
        LogEvent event = parser.parse(RECV, "payment-host.log", 2).orElseThrow();

        assertEquals(Instant.parse("2026-12-18T09:14:03.150Z"), event.timestamp());
        assertEquals(Component.PAYMENT_HOST, event.component());
        assertEquals(Direction.RECV, event.direction());
        assertEquals("RECV", event.eventType());
        assertEquals(Mti.FINANCIAL_REQUEST, event.mti());
        assertEquals(new CorrelationKey("ATM00417", "000123", "1218091403"), event.key());
        assertEquals("635209000123", event.rrn());
        assertNull(event.responseCode());
        assertEquals(500_000L, event.amountMinor());
        assertNull(event.maskedPan());
        assertNull(event.peer());
        assertEquals("payment-host.log", event.sourceFile());
        assertEquals(2, event.lineNumber());
    }

    @Test
    void send0210WithResponseCode() {
        LogEvent event = parser.parse(SEND, "issuer-bank.log", 3).orElseThrow();

        assertEquals(Instant.parse("2026-12-18T09:14:03.480Z"), event.timestamp());
        assertEquals(Component.ISSUER_BANK, event.component());
        assertEquals(Direction.SEND, event.direction());
        assertEquals(Mti.FINANCIAL_RESPONSE, event.mti());
        assertEquals("00", event.responseCode());
        assertEquals(500_000L, event.amountMinor());
    }

    @Test
    void wrongColumnCountIsAnError() {
        String line = "2026-12-18 09:14:03.150|PAYMENT_HOST|RECV|0200|ATM00417|000123";

        ParseError error = errorOn(line);

        assertTrue(error.reason().contains("10"));
    }

    @Test
    void badTimestampIsAnError() {
        String line = "not-a-time|PAYMENT_HOST|RECV|0200|ATM00417|000123|1218091403|635209000123||500000";

        ParseError error = errorOn(line);

        assertTrue(error.reason().contains("timestamp"));
    }

    private ParseError errorOn(String line) {
        ParseResult result = new LogIngestionService(List.of(parser))
                .ingest("payment-host.log", List.of(line));
        assertTrue(result.events().isEmpty());
        assertEquals(1, result.errors().size());
        ParseError error = result.errors().get(0);
        assertEquals(1, error.lineNo());
        assertEquals(line, error.rawLine());
        return error;
    }
}
