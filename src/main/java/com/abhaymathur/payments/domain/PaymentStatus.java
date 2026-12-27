package com.abhaymathur.payments.domain;

/**
 * Payment lifecycle states.
 *
 * <pre>
 * CREATED --authorize--&gt; AUTHORIZED --capture--&gt; CAPTURED --refund(partial)--&gt; PARTIALLY_REFUNDED
 *    |                        |                        |                                |
 *    +--------- fail ---------+                        +--refund(full)------------------+--&gt; REFUNDED
 * </pre>
 */
public enum PaymentStatus {
    CREATED,
    AUTHORIZED,
    CAPTURED,
    PARTIALLY_REFUNDED,
    REFUNDED,
    FAILED
}
