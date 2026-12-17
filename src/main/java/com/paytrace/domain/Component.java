package com.paytrace.domain;

import java.util.Optional;

public enum Component {
    ATM_GATEWAY,
    SWITCH,
    PAYMENT_HOST,
    ISSUER_BANK;

    /**
     * Next hop on the request route
     * {@code ATM_GATEWAY -> SWITCH -> PAYMENT_HOST -> ISSUER_BANK}.
     */
    public Optional<Component> next() {
        return switch (this) {
            case ATM_GATEWAY -> Optional.of(SWITCH);
            case SWITCH -> Optional.of(PAYMENT_HOST);
            case PAYMENT_HOST -> Optional.of(ISSUER_BANK);
            case ISSUER_BANK -> Optional.empty();
        };
    }
}
