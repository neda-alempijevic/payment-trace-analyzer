package com.paytrace.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LogEventTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "4111111111111111",
            "4111 1111 1111 1111",
            "4111-1111-1111-1111"
    })
    void fullPanIsRejected(String pan) {
        assertThrows(IllegalArgumentException.class, () -> event(pan));
    }

    @Test
    void evidenceIsSourceFileAndLineNumber() {
        LogEvent event = event("411111******1111");

        assertEquals("atm-gateway.log:42", event.evidence());
    }

    private static LogEvent event(String maskedPan) {
        return new LogEvent(
                Instant.parse("2026-12-18T09:14:03Z"),
                Component.ATM_GATEWAY,
                Direction.SEND,
                "FORWARD",
                Mti.FINANCIAL_REQUEST,
                new CorrelationKey("ATM00417", "000123", "1218091403"),
                "654321987654",
                null,
                10_000L,
                maskedPan,
                null,
                null,
                "atm-gateway.log",
                42
        );
    }
}
