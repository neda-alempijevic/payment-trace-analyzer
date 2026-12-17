package com.paytrace.ingest;

import com.paytrace.domain.Component;
import com.paytrace.domain.CorrelationKey;
import com.paytrace.domain.Direction;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeyValueLineParserTest {

    private static final String SEND = "2026-12-18T09:14:03.120Z level=INFO comp=ATM_GATEWAY event=SEND "
            + "mti=0200 tid=ATM00417 stan=000123 tdt=1218091403 rrn=635209000123 "
            + "pan=476173******0010 amount=500000 cur=941";

    private static final String RECV = "2026-12-18T09:14:03.540Z level=INFO comp=ATM_GATEWAY event=RECV "
            + "mti=0210 tid=ATM00417 stan=000123 tdt=1218091403 rrn=635209000123 rc=00";

    private static final String TIMEOUT = "2026-12-18T09:14:06.120Z level=WARN comp=ATM_GATEWAY event=TIMEOUT "
            + "tid=ATM00417 stan=000123 tdt=1218091403 waitedMs=3000";

    private final KeyValueLineParser parser = new KeyValueLineParser();

    @Test
    void send0200WithAllFields() {
        LogEvent event = parser.parse(SEND, "atm-gateway.log", 4).orElseThrow();

        assertEquals(Instant.parse("2026-12-18T09:14:03.120Z"), event.timestamp());
        assertEquals(Component.ATM_GATEWAY, event.component());
        assertEquals(Direction.SEND, event.direction());
        assertEquals("SEND", event.eventType());
        assertEquals(Mti.FINANCIAL_REQUEST, event.mti());
        assertEquals(new CorrelationKey("ATM00417", "000123", "1218091403"), event.key());
        assertEquals("635209000123", event.rrn());
        assertNull(event.responseCode());
        assertEquals(500_000L, event.amountMinor());
        assertEquals("476173******0010", event.maskedPan());
        assertNull(event.peer());
        assertNull(event.waitedMs());
        assertEquals("atm-gateway.log", event.sourceFile());
        assertEquals(4, event.lineNumber());
    }

    @Test
    void recv0210WithResponseCode() {
        LogEvent event = parser.parse(RECV, "atm-gateway.log", 5).orElseThrow();

        assertEquals(Direction.RECV, event.direction());
        assertEquals("RECV", event.eventType());
        assertEquals(Mti.FINANCIAL_RESPONSE, event.mti());
        assertEquals("00", event.responseCode());
        assertEquals("635209000123", event.rrn());
        assertNull(event.amountMinor());
        assertNull(event.maskedPan());
    }

    @Test
    void localTimeoutWithWaitedMs() {
        LogEvent event = parser.parse(TIMEOUT, "atm-gateway.log", 8).orElseThrow();

        assertEquals(Direction.LOCAL, event.direction());
        assertEquals("TIMEOUT", event.eventType());
        assertNull(event.mti());
        assertEquals(3_000L, event.waitedMs());
        assertEquals(new CorrelationKey("ATM00417", "000123", "1218091403"), event.key());
    }

    @Test
    void sendKeepsPeerComponent() {
        String line = "2026-12-18T09:14:03.141Z level=INFO comp=SWITCH event=SEND mti=0200 "
                + "tid=ATM00417 stan=000123 tdt=1218091403 rrn=635209000123 to=PAYMENT_HOST";

        LogEvent event = parser.parse(line, "switch.log", 2).orElseThrow();

        assertEquals(Component.SWITCH, event.component());
        assertEquals(Component.PAYMENT_HOST, event.peer());
        assertEquals(Direction.SEND, event.direction());
    }

    @Test
    void unknownMtiIsAnError() {
        String line = SEND.replace("mti=0200", "mti=0100");

        ParseError error = errorOn(line);

        assertTrue(error.reason().contains("MTI"));
    }

    @Test
    void missingStanIsAnError() {
        String line = SEND.replace("stan=000123 ", "");

        ParseError error = errorOn(line);

        assertTrue(error.reason().contains("stan"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "4111111111111111",
            "4111-1111-1111-1111",
            "4111 1111 1111 1111"
    })
    void fullPanIsAnError(String pan) {
        String line = SEND.replace("476173******0010", pan);

        ParseError error = errorOn(line);

        assertTrue(error.reason().contains("PAN"));
        assertEquals(line, error.rawLine());
    }

    private ParseError errorOn(String line) {
        ParseResult result = new LogIngestionService(List.of(parser))
                .ingest("atm-gateway.log", List.of(line));
        assertTrue(result.events().isEmpty());
        assertEquals(1, result.errors().size());
        ParseError error = result.errors().get(0);
        assertEquals(1, error.lineNo());
        assertEquals("atm-gateway.log", error.sourceFile());
        return error;
    }
}
