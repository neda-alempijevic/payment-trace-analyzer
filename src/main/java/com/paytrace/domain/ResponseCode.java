package com.paytrace.domain;

import java.util.Optional;

/**
 * Action code carried on a response.
 * Business declines are decisions about the card or the cardholder.
 * Technical declines mean a component on the path could not complete the exchange.
 */
public enum ResponseCode {
    APPROVED("00", "Approved", Category.APPROVED),
    DO_NOT_HONOR("05", "Do not honor", Category.BUSINESS_DECLINE),
    INVALID_CARD_NUMBER("14", "Invalid card number", Category.BUSINESS_DECLINE),
    INSUFFICIENT_FUNDS("51", "Insufficient funds", Category.BUSINESS_DECLINE),
    EXCEEDS_WITHDRAWAL_LIMIT("61", "Exceeds withdrawal limit", Category.BUSINESS_DECLINE),
    ISSUER_OR_SWITCH_INOPERATIVE("91", "Issuer or switch inoperative", Category.TECHNICAL_DECLINE),
    DUPLICATE_TRANSMISSION("94", "Duplicate transmission", Category.TECHNICAL_DECLINE),
    SYSTEM_MALFUNCTION("96", "System malfunction", Category.TECHNICAL_DECLINE);

    private final String code;
    private final String description;
    private final Category category;

    ResponseCode(String code, String description, Category category) {
        this.code = code;
        this.description = description;
        this.category = category;
    }

    public String code() {
        return code;
    }

    public String description() {
        return description;
    }

    public Category category() {
        return category;
    }

    public static Optional<ResponseCode> fromCode(String code) {
        for (ResponseCode value : values()) {
            if (value.code.equals(code)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }

    public enum Category {
        APPROVED,
        BUSINESS_DECLINE,
        TECHNICAL_DECLINE
    }
}
