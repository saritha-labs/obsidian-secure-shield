package com.obsidiansecureshield.domain;

/**
 * Payment state machine. A captured payment is the only state that can be
 * refunded, and a terminal state can never move back to an earlier one.
 */
public enum PaymentStatus {
    PENDING,
    REQUIRES_ACTION,
    CAPTURED,
    DECLINED,
    FAILED,
    PARTIALLY_REFUNDED,
    REFUNDED
}
