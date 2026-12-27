package com.abhaymathur.payments.api;

import com.abhaymathur.payments.api.PaymentDtos.AmountRequest;
import com.abhaymathur.payments.api.PaymentDtos.CreatePaymentRequest;
import com.abhaymathur.payments.api.PaymentDtos.FailRequest;
import com.abhaymathur.payments.api.PaymentDtos.PaymentResponse;
import com.abhaymathur.payments.domain.PaymentService;
import com.abhaymathur.payments.domain.PaymentStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/v1/payments")
@Tag(name = "Payments", description = "Payment lifecycle: create, authorize, capture, refund, fail")
public class PaymentController {

    private final PaymentService service;

    public PaymentController(PaymentService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Create a payment (idempotent)",
            description = "Replaying the same Idempotency-Key with the same payload returns the "
                    + "original payment with 200 and Idempotency-Replayed: true. Reusing the key "
                    + "with a different payload returns 409.")
    public ResponseEntity<PaymentResponse> create(
            @Parameter(description = "Client-generated unique key for this payment attempt", required = true)
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String idempotencyKey,
            @Valid @RequestBody CreatePaymentRequest request) {

        PaymentService.CreateResult result = service.create(
                new PaymentService.CreateCommand(request.merchantId(), request.amountMinor(), request.currency()),
                idempotencyKey);

        PaymentResponse body = PaymentResponse.from(result.payment());
        if (result.replayed()) {
            return ResponseEntity.ok()
                    .header("Idempotency-Replayed", "true")
                    .body(body);
        }
        return ResponseEntity
                .created(URI.create("/api/v1/payments/" + body.id()))
                .body(body);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a payment by id")
    public PaymentResponse get(@PathVariable UUID id) {
        return PaymentResponse.from(service.get(id));
    }

    @GetMapping
    @Operation(summary = "List payments, optionally filtered by merchant and status")
    public Page<PaymentResponse> list(
            @RequestParam(required = false) String merchantId,
            @RequestParam(required = false) PaymentStatus status,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return service.list(merchantId, status, pageable).map(PaymentResponse::from);
    }

    @PostMapping("/{id}/authorize")
    @Operation(summary = "Authorize a created payment for its full amount")
    public PaymentResponse authorize(@PathVariable UUID id) {
        return PaymentResponse.from(service.authorize(id));
    }

    @PostMapping("/{id}/capture")
    @Operation(summary = "Capture an authorized payment (full amount if none given)")
    public PaymentResponse capture(@PathVariable UUID id,
                                   @Valid @RequestBody(required = false) AmountRequest request) {
        return PaymentResponse.from(service.capture(id, request == null ? null : request.amountMinor()));
    }

    @PostMapping("/{id}/refund")
    @Operation(summary = "Refund a captured payment, partially or in full")
    public PaymentResponse refund(@PathVariable UUID id,
                                  @Valid @RequestBody(required = false) AmountRequest request) {
        return PaymentResponse.from(service.refund(id, request == null ? null : request.amountMinor()));
    }

    @PostMapping("/{id}/fail")
    @Operation(summary = "Mark a created or authorized payment as failed")
    public PaymentResponse fail(@PathVariable UUID id,
                                @Valid @RequestBody(required = false) FailRequest request) {
        return PaymentResponse.from(service.fail(id, request == null ? null : request.reason()));
    }
}
