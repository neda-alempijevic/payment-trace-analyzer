package com.paytrace.simulate;

/**
 * One simulated cardholder situation, and the root-cause code a later
 * analysis should reach. The code is a plain string so this package stays
 * free of the detector layer.
 */
public enum Scenario {
    HAPPY_PATH(
            "NONE",
            "Approved round trip and cash dispensed"),
    TIMEOUT_THEN_REVERSAL(
            "LATE_RESPONSE_REVERSED",
            "Issuer approves after the ATM timed out and reversed"),
    DECLINED(
            "BUSINESS_DECLINE",
            "Issuer declines the request"),
    MISSING_RESPONSE(
            "LOST_BETWEEN_HOPS",
            "Request leaves the switch and never arrives at the payment host"),
    RETRY_AFTER_REVERSAL(
            "PROCESSED_AFTER_REVERSAL",
            "Switch resends the original request after reversal and it is approved"),
    SLOW_ISSUER(
            "SLOW_COMPONENT",
            "Issuer answers slowly, still inside the ATM wait"),
    DUPLICATE_TRANSACTION(
            "SUSPECTED_DUPLICATE",
            "Two approvals for the same card, amount and terminal"),
    ISSUER_UNAVAILABLE(
            "TECHNICAL_DECLINE",
            "Switch returns a technical decline and the issuer logs nothing");

    private final String expectedRootCause;
    private final String description;

    Scenario(String expectedRootCause, String description) {
        this.expectedRootCause = expectedRootCause;
        this.description = description;
    }

    public String expectedRootCause() {
        return expectedRootCause;
    }

    public String description() {
        return description;
    }
}
