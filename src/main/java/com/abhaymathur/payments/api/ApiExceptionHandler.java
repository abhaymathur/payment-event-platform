package com.abhaymathur.payments.api;

import com.abhaymathur.payments.domain.Exceptions;
import com.abhaymathur.payments.domain.InvalidPaymentOperationException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.net.URI;
import java.util.stream.Collectors;

/** Maps every failure to a consistent RFC 7807 {@code application/problem+json} body. */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(Exceptions.PaymentNotFoundException.class)
    ProblemDetail notFound(Exceptions.PaymentNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "payment-not-found", ex.getMessage());
    }

    @ExceptionHandler(Exceptions.IdempotencyConflictException.class)
    ProblemDetail idempotencyConflict(Exceptions.IdempotencyConflictException ex) {
        return problem(HttpStatus.CONFLICT, "idempotency-conflict", ex.getMessage());
    }

    @ExceptionHandler(InvalidPaymentOperationException.class)
    ProblemDetail invalidOperation(InvalidPaymentOperationException ex) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "invalid-payment-operation", ex.getMessage());
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ProblemDetail concurrentModification(ObjectOptimisticLockingFailureException ex) {
        return problem(HttpStatus.CONFLICT, "concurrent-modification",
                "The payment was modified concurrently; re-read it and retry");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail validation(MethodArgumentNotValidException ex) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return problem(HttpStatus.BAD_REQUEST, "validation-failed", detail);
    }

    @ExceptionHandler({ConstraintViolationException.class, MethodArgumentTypeMismatchException.class})
    ProblemDetail badRequest(Exception ex) {
        return problem(HttpStatus.BAD_REQUEST, "bad-request", ex.getMessage());
    }

    private ProblemDetail problem(HttpStatus status, String type, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("https://github.com/abhaymathur/payment-event-platform/problems/" + type));
        problem.setTitle(status.getReasonPhrase());
        return problem;
    }
}
