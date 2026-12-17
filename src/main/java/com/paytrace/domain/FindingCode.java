package com.paytrace.domain;

public enum FindingCode {
    NONE,
    BUSINESS_DECLINE,
    TECHNICAL_DECLINE,
    TIMEOUT,
    LATE_RESPONSE_REVERSED,
    LOST_BETWEEN_HOPS,
    NO_RESPONSE_FROM_COMPONENT,
    REVERSAL_UNCONFIRMED,
    PROCESSED_AFTER_REVERSAL,
    RETRANSMISSION,
    SLOW_COMPONENT,
    SUSPECTED_DUPLICATE,
    /** The trace does not contain enough evidence to choose a root cause. */
    INSUFFICIENT_EVIDENCE
}
