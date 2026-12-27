package com.abhaymathur.payments.api;

import com.abhaymathur.payments.domain.Payment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** Request and response payloads for the payment API. */
public final class PaymentDtos {

    private PaymentDtos() {
    }

    public record CreatePaymentRequest(
            @NotBlank @Size(max = 64) String merchantId,
            @Positive long amountMinor,
            @NotBlank @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO 4217 currency code, e.g. EUR")
            String currency) {
    }

    /** Optional amount for capture/refund; omit to use the full remaining amount. */
    public record AmountRequest(@Positive Long amountMinor) {
    }

    public record FailRequest(@Size(max = 255) String reason) {
    }

    public record PaymentResponse(
            UUID id,
            String merchantId,
            long amountMinor,
            long authorizedMinor,
            long capturedMinor,
            long refundedMinor,
            String currency,
            String status,
            String failureReason,
            Instant createdAt,
            Instant updatedAt) {

        public static PaymentResponse from(Payment payment) {
            return new PaymentResponse(
                    payment.getId(),
                    payment.getMerchantId(),
                    payment.getAmountMinor(),
                    payment.getAuthorizedMinor(),
                    payment.getCapturedMinor(),
                    payment.getRefundedMinor(),
                    payment.getCurrency(),
                    payment.getStatus().name(),
                    payment.getFailureReason(),
                    payment.getCreatedAt(),
                    payment.getUpdatedAt());
        }
    }
}
