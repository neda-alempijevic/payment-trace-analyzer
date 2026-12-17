package com.paytrace.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CorrelationKeyTest {

    @Test
    void validKeyToStringAndParseRoundTrip() {
        CorrelationKey key = new CorrelationKey("ATM00417", "000123", "1218091403");

        assertEquals("ATM00417-000123-1218091403", key.toString());
        assertEquals(key, CorrelationKey.parse(key.toString()));
    }

    @Test
    void sameStanWithDifferentTransmissionDateTimeAreDifferentKeys() {
        CorrelationKey first = new CorrelationKey("ATM00417", "000123", "1218091403");
        CorrelationKey second = new CorrelationKey("ATM00417", "000123", "1218101403");

        assertEquals(first.stan(), second.stan());
        assertNotEquals(first, second);
    }

    @ParameterizedTest
    @ValueSource(strings = {"00123", "00012A", "ABCDEF"})
    void invalidStanThrows(String stan) {
        assertThrows(IllegalArgumentException.class,
                () -> new CorrelationKey("ATM00417", stan, "1218091403"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t"})
    void blankTerminalIdThrows(String terminalId) {
        assertThrows(IllegalArgumentException.class,
                () -> new CorrelationKey(terminalId, "000123", "1218091403"));
    }
}
