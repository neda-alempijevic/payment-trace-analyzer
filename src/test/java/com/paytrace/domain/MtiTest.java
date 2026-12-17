package com.paytrace.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MtiTest {

    @ParameterizedTest
    @EnumSource(Mti.class)
    void fromCodeRoundTrip(Mti mti) {
        assertEquals(mti, Mti.fromCode(mti.code()));
    }

    @Test
    void unknownCodeThrows() {
        assertThrows(IllegalArgumentException.class, () -> Mti.fromCode("9999"));
    }

    @ParameterizedTest
    @EnumSource(Mti.class)
    void expectedResponseMapping(Mti mti) {
        Optional<Mti> expected = switch (mti) {
            case FINANCIAL_REQUEST -> Optional.of(Mti.FINANCIAL_RESPONSE);
            case REVERSAL_REQUEST -> Optional.of(Mti.REVERSAL_RESPONSE);
            case REVERSAL_ADVICE -> Optional.of(Mti.REVERSAL_ADVICE_RESPONSE);
            case FINANCIAL_RESPONSE, REVERSAL_RESPONSE, REVERSAL_ADVICE_RESPONSE -> Optional.empty();
        };
        assertEquals(expected, mti.expectedResponse());
    }
}
