package com.paytrace.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResponseCodeTest {

    @ParameterizedTest
    @EnumSource(ResponseCode.class)
    void categoryOfEachCode(ResponseCode code) {
        ResponseCode.Category expected = switch (code) {
            case APPROVED -> ResponseCode.Category.APPROVED;
            case DO_NOT_HONOR, INVALID_CARD_NUMBER, INSUFFICIENT_FUNDS, EXCEEDS_WITHDRAWAL_LIMIT ->
                    ResponseCode.Category.BUSINESS_DECLINE;
            case ISSUER_OR_SWITCH_INOPERATIVE, DUPLICATE_TRANSMISSION, SYSTEM_MALFUNCTION ->
                    ResponseCode.Category.TECHNICAL_DECLINE;
        };
        assertEquals(expected, code.category());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"99", "5", "000"})
    void unknownCodeIsEmpty(String code) {
        assertTrue(ResponseCode.fromCode(code).isEmpty());
    }
}
