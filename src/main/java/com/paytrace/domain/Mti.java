package com.paytrace.domain;

import java.util.Optional;

public enum Mti {
    FINANCIAL_REQUEST("0200"),
    FINANCIAL_RESPONSE("0210"),
    REVERSAL_REQUEST("0400"),
    REVERSAL_RESPONSE("0410"),
    REVERSAL_ADVICE("0420"),
    REVERSAL_ADVICE_RESPONSE("0430");

    private final String code;

    Mti(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static Mti fromCode(String code) {
        for (Mti mti : values()) {
            if (mti.code.equals(code)) {
                return mti;
            }
        }
        throw new IllegalArgumentException("Unknown MTI code: " + code);
    }

    /** Request and advice messages, which expect a matching response. */
    public boolean isRequest() {
        return switch (this) {
            case FINANCIAL_REQUEST, REVERSAL_REQUEST, REVERSAL_ADVICE -> true;
            case FINANCIAL_RESPONSE, REVERSAL_RESPONSE, REVERSAL_ADVICE_RESPONSE -> false;
        };
    }

    public boolean isResponse() {
        return switch (this) {
            case FINANCIAL_RESPONSE, REVERSAL_RESPONSE, REVERSAL_ADVICE_RESPONSE -> true;
            case FINANCIAL_REQUEST, REVERSAL_REQUEST, REVERSAL_ADVICE -> false;
        };
    }

    public boolean isReversal() {
        return switch (this) {
            case REVERSAL_REQUEST, REVERSAL_RESPONSE, REVERSAL_ADVICE, REVERSAL_ADVICE_RESPONSE -> true;
            case FINANCIAL_REQUEST, FINANCIAL_RESPONSE -> false;
        };
    }

    /**
     * Response this message should be paired with.
     * Financial request {@code 0200} expects {@code 0210}, reversal request
     * {@code 0400} expects {@code 0410}, and reversal advice {@code 0420}
     * expects {@code 0430}.
     */
    public Optional<Mti> expectedResponse() {
        return switch (this) {
            case FINANCIAL_REQUEST -> Optional.of(FINANCIAL_RESPONSE);
            case REVERSAL_REQUEST -> Optional.of(REVERSAL_RESPONSE);
            case REVERSAL_ADVICE -> Optional.of(REVERSAL_ADVICE_RESPONSE);
            case FINANCIAL_RESPONSE, REVERSAL_RESPONSE, REVERSAL_ADVICE_RESPONSE -> Optional.empty();
        };
    }
}
