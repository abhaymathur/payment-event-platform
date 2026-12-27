package com.abhaymathur.payments.domain;

/** Raised when a lifecycle transition is not allowed from the current state. */
public class InvalidPaymentOperationException extends RuntimeException {

    public InvalidPaymentOperationException(String message) {
        super(message);
    }
}
