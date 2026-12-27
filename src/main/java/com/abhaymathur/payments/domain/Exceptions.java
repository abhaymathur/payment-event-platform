package com.abhaymathur.payments.domain;

import java.util.UUID;

/** Domain exceptions, mapped to RFC 7807 problem responses by the API layer. */
public final class Exceptions {

    private Exceptions() {
    }

    public static class PaymentNotFoundException extends RuntimeException {
        public PaymentNotFoundException(UUID id) {
            super("Payment not found: " + id);
        }
    }

    public static class IdempotencyConflictException extends RuntimeException {
        public IdempotencyConflictException(String key) {
            super("Idempotency-Key '" + key + "' was already used with a different request payload");
        }
    }
}
