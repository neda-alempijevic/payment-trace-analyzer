package com.paytrace.domain;

public enum Outcome {
    APPROVED,
    DECLINED,
    FAILED,
    REVERSED,
    INCONSISTENT,
    /**
     * The logs are too incomplete to decide. This is not a failure:
     * a missing or reordered line is not evidence the transaction failed.
     */
    UNKNOWN
}
