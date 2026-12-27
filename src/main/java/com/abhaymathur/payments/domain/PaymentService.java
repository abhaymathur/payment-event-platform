package com.abhaymathur.payments.domain;

import com.abhaymathur.payments.infra.OutboxEventRepository;
import com.abhaymathur.payments.infra.PaymentRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Application service for the payment lifecycle.
 *
 * <p>Every state change writes an outbox event in the same transaction, so an
 * event exists if and only if the state change committed. Creation is
 * idempotent: replaying the same {@code Idempotency-Key} with the same payload
 * returns the original payment; reusing the key with a different payload is a
 * conflict.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository payments;
    private final OutboxEventRepository outbox;
    private final ObjectMapper objectMapper;

    public PaymentService(PaymentRepository payments, OutboxEventRepository outbox,
                          ObjectMapper objectMapper) {
        this.payments = payments;
        this.outbox = outbox;
        this.objectMapper = objectMapper;
    }

    public record CreateCommand(String merchantId, long amountMinor, String currency) {
    }

    public record CreateResult(Payment payment, boolean replayed) {
    }

    @Transactional
    public CreateResult create(CreateCommand command, String idempotencyKey) {
        String requestHash = hash(command);

        var existing = payments.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), requestHash, idempotencyKey);
        }

        Payment payment = new Payment(command.merchantId(), command.amountMinor(),
                command.currency(), idempotencyKey, requestHash);
        try {
            payments.saveAndFlush(payment);
        } catch (DataIntegrityViolationException race) {
            // A concurrent request with the same key won the insert race.
            // The unique constraint is the arbiter; return the winner.
            Payment winner = payments.findByIdempotencyKey(idempotencyKey)
                    .orElseThrow(() -> race);
            return replay(winner, requestHash, idempotencyKey);
        }
        appendEvent(payment, "payment.created");
        log.info("Payment created id={} merchant={} amountMinor={} currency={}",
                payment.getId(), payment.getMerchantId(), payment.getAmountMinor(), payment.getCurrency());
        return new CreateResult(payment, false);
    }

    private CreateResult replay(Payment existing, String requestHash, String idempotencyKey) {
        if (!existing.getRequestHash().equals(requestHash)) {
            throw new Exceptions.IdempotencyConflictException(idempotencyKey);
        }
        log.info("Idempotent replay for payment id={}", existing.getId());
        return new CreateResult(existing, true);
    }

    @Transactional
    public Payment authorize(UUID id) {
        Payment payment = get(id);
        payment.authorize();
        appendEvent(payment, "payment.authorized");
        return payment;
    }

    @Transactional
    public Payment capture(UUID id, Long amountMinor) {
        Payment payment = get(id);
        payment.capture(amountMinor);
        appendEvent(payment, "payment.captured");
        return payment;
    }

    @Transactional
    public Payment refund(UUID id, Long amountMinor) {
        Payment payment = get(id);
        payment.refund(amountMinor);
        appendEvent(payment, payment.getStatus() == PaymentStatus.REFUNDED
                ? "payment.refunded" : "payment.partially_refunded");
        return payment;
    }

    @Transactional
    public Payment fail(UUID id, String reason) {
        Payment payment = get(id);
        payment.fail(reason);
        appendEvent(payment, "payment.failed");
        return payment;
    }

    @Transactional(readOnly = true)
    public Payment get(UUID id) {
        return payments.findById(id)
                .orElseThrow(() -> new Exceptions.PaymentNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public Page<Payment> list(String merchantId, PaymentStatus status, Pageable pageable) {
        if (merchantId != null && status != null) {
            return payments.findByMerchantIdAndStatus(merchantId, status, pageable);
        }
        if (merchantId != null) {
            return payments.findByMerchantId(merchantId, pageable);
        }
        if (status != null) {
            return payments.findByStatus(status, pageable);
        }
        return payments.findAll(pageable);
    }

    private void appendEvent(Payment payment, String eventType) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", eventType);
        payload.put("paymentId", payment.getId().toString());
        payload.put("merchantId", payment.getMerchantId());
        payload.put("status", payment.getStatus().name());
        payload.put("amountMinor", payment.getAmountMinor());
        payload.put("authorizedMinor", payment.getAuthorizedMinor());
        payload.put("capturedMinor", payment.getCapturedMinor());
        payload.put("refundedMinor", payment.getRefundedMinor());
        payload.put("currency", payment.getCurrency());
        payload.put("occurredAt", Instant.now().toString());
        try {
            outbox.save(new OutboxEvent("Payment", payment.getId(), eventType,
                    objectMapper.writeValueAsString(payload)));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize outbox event", e);
        }
    }

    private String hash(CreateCommand command) {
        String canonical = command.merchantId() + '|' + command.amountMinor() + '|' + command.currency();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
