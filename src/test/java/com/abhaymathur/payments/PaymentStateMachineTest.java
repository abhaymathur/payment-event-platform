package com.abhaymathur.payments;

import com.abhaymathur.payments.domain.InvalidPaymentOperationException;
import com.abhaymathur.payments.domain.Payment;
import com.abhaymathur.payments.domain.PaymentStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentStateMachineTest {

    private Payment newPayment() {
        return new Payment("merchant-1", 10_000, "EUR", "key-1", "hash");
    }

    @Test
    void happyPathToFullRefund() {
        Payment payment = newPayment();
        payment.authorize();
        payment.capture(null);
        payment.refund(null);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(payment.getCapturedMinor()).isEqualTo(10_000);
        assertThat(payment.getRefundedMinor()).isEqualTo(10_000);
    }

    @Test
    void refundCannotExceedCaptured() {
        Payment payment = newPayment();
        payment.authorize();
        payment.capture(4_000L);

        assertThatThrownBy(() -> payment.refund(4_001L))
                .isInstanceOf(InvalidPaymentOperationException.class);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CAPTURED);
    }

    @Test
    void capturedPaymentCannotFail() {
        Payment payment = newPayment();
        payment.authorize();
        payment.capture(null);

        assertThatThrownBy(() -> payment.fail("too late"))
                .isInstanceOf(InvalidPaymentOperationException.class);
    }
}
