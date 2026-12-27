package com.abhaymathur.payments.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/**
 * A payment and its lifecycle state machine.
 *
 * <p>Amounts are stored in minor units (cents) as {@code long} to avoid
 * floating-point rounding on money. All state transitions are validated here,
 * in the domain object, so no caller can move a payment into an illegal state.
 */
@Entity
@Table(name = "payments")
public class Payment {

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false, length = 64)
    private String merchantId;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(name = "authorized_minor", nullable = false)
    private long authorizedMinor;

    @Column(name = "captured_minor", nullable = false)
    private long capturedMinor;

    @Column(name = "refunded_minor", nullable = false)
    private long refundedMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private PaymentStatus status;

    @Column(name = "idempotency_key", nullable = false, length = 128, unique = true)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Payment() {
        // JPA
    }

    public Payment(String merchantId, long amountMinor, String currency,
                   String idempotencyKey, String requestHash) {
        this.id = UUID.randomUUID();
        this.merchantId = merchantId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.status = PaymentStatus.CREATED;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void authorize() {
        require(PaymentStatus.CREATED, "authorize");
        this.authorizedMinor = this.amountMinor;
        this.status = PaymentStatus.AUTHORIZED;
        touch();
    }

    /** @param amountMinor amount to capture, or {@code null} to capture the full authorized amount */
    public void capture(Long amountMinor) {
        require(PaymentStatus.AUTHORIZED, "capture");
        long toCapture = amountMinor == null ? this.authorizedMinor : amountMinor;
        if (toCapture <= 0 || toCapture > this.authorizedMinor) {
            throw new InvalidPaymentOperationException(
                    "Capture amount must be between 1 and the authorized amount (" + authorizedMinor + ")");
        }
        this.capturedMinor = toCapture;
        this.status = PaymentStatus.CAPTURED;
        touch();
    }

    /** @param amountMinor amount to refund, or {@code null} to refund everything still refundable */
    public void refund(Long amountMinor) {
        if (status != PaymentStatus.CAPTURED && status != PaymentStatus.PARTIALLY_REFUNDED) {
            throw new InvalidPaymentOperationException(
                    "Cannot refund a payment in state " + status);
        }
        long refundable = capturedMinor - refundedMinor;
        long toRefund = amountMinor == null ? refundable : amountMinor;
        if (toRefund <= 0 || toRefund > refundable) {
            throw new InvalidPaymentOperationException(
                    "Refund amount must be between 1 and the refundable amount (" + refundable + ")");
        }
        this.refundedMinor += toRefund;
        this.status = refundedMinor == capturedMinor
                ? PaymentStatus.REFUNDED
                : PaymentStatus.PARTIALLY_REFUNDED;
        touch();
    }

    public void fail(String reason) {
        if (status != PaymentStatus.CREATED && status != PaymentStatus.AUTHORIZED) {
            throw new InvalidPaymentOperationException(
                    "Cannot fail a payment in state " + status);
        }
        this.status = PaymentStatus.FAILED;
        this.failureReason = reason;
        touch();
    }

    private void require(PaymentStatus expected, String operation) {
        if (status != expected) {
            throw new InvalidPaymentOperationException(
                    "Cannot " + operation + " a payment in state " + status
                            + " (expected " + expected + ")");
        }
    }

    private void touch() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getMerchantId() { return merchantId; }
    public long getAmountMinor() { return amountMinor; }
    public long getAuthorizedMinor() { return authorizedMinor; }
    public long getCapturedMinor() { return capturedMinor; }
    public long getRefundedMinor() { return refundedMinor; }
    public String getCurrency() { return currency; }
    public PaymentStatus getStatus() { return status; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public String getFailureReason() { return failureReason; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
