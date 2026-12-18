package com.paytrace.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResponsePanScanTest {

    @Test
    void runIdWithALongDigitRunIsNotAPan() {
        String body = "{\"runId\":\"00000000-0000-4000-8000-123456789012\","
                + "\"key\":\"ATM00421-992798-1218125850\"}";

        assertFalse(ResponsePanScan.containsFullPan(body), body);
    }

    @Test
    void consecutiveCardDigitsAreAPan() {
        assertTrue(ResponsePanScan.containsFullPan("{\"pan\":\"4111111111111111\"}"));
        assertTrue(ResponsePanScan.containsFullPan("{\"pan\":\"4111-1111-1111-1111\"}"));
    }
}
