package com.example.order.api;

import com.example.order.application.IdempotencyConflictException;
import com.example.order.application.InvalidIdempotencyKeyException;
import com.example.order.application.InvalidOrderException;
import com.example.order.application.InvalidPaymentConflictResolutionException;
import com.example.order.application.OrderNotFoundException;
import com.example.order.application.PaymentConflictNotFoundException;
import com.example.order.application.PaymentConflictResolvedException;
import com.example.order.catalog.ProductCatalogContractException;
import com.example.order.catalog.ProductCatalogUnavailableException;
import com.example.order.inventory.InsufficientStockException;
import com.example.order.inventory.InventoryContractException;
import com.example.order.inventory.InventoryReservationConflictException;
import com.example.order.inventory.InventoryUnavailableException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
public class OrderExceptionHandler {

    @ExceptionHandler(OrderNotFoundException.class)
    ResponseEntity<ProblemDetail> orderNotFound(OrderNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "order_not_found", exception.getMessage());
    }

    @ExceptionHandler(PaymentConflictNotFoundException.class)
    ResponseEntity<ProblemDetail> paymentConflictNotFound(PaymentConflictNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "payment_conflict_not_found", exception.getMessage());
    }

    @ExceptionHandler(PaymentConflictResolvedException.class)
    ResponseEntity<ProblemDetail> paymentConflictResolved(PaymentConflictResolvedException exception) {
        return problem(HttpStatus.CONFLICT, "payment_conflict_resolved", exception.getMessage());
    }

    @ExceptionHandler(InvalidPaymentConflictResolutionException.class)
    ResponseEntity<ProblemDetail> invalidPaymentConflictResolution(
            InvalidPaymentConflictResolutionException exception
    ) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "invalid_payment_conflict_resolution",
                exception.getMessage()
        );
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    ResponseEntity<ProblemDetail> idempotencyConflict(IdempotencyConflictException exception) {
        return problem(HttpStatus.CONFLICT, "idempotency_conflict", exception.getMessage());
    }

    @ExceptionHandler(InvalidIdempotencyKeyException.class)
    ResponseEntity<ProblemDetail> invalidIdempotencyKey(InvalidIdempotencyKeyException exception) {
        return problem(HttpStatus.BAD_REQUEST, "invalid_idempotency_key", exception.getMessage());
    }

    @ExceptionHandler(InvalidOrderException.class)
    ResponseEntity<ProblemDetail> invalidOrder(InvalidOrderException exception) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "invalid_order", exception.getMessage());
    }

    @ExceptionHandler(ProductCatalogUnavailableException.class)
    ResponseEntity<ProblemDetail> catalogUnavailable(ProductCatalogUnavailableException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE,
                exception.getMessage()
        );
        problem.setProperty("code", "catalog_unavailable");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header("Retry-After", "1")
                .body(problem);
    }

    @ExceptionHandler(ProductCatalogContractException.class)
    ResponseEntity<ProblemDetail> catalogContract(ProductCatalogContractException exception) {
        return problem(HttpStatus.BAD_GATEWAY, "catalog_invalid_response", exception.getMessage());
    }

    @ExceptionHandler(InsufficientStockException.class)
    ResponseEntity<ProblemDetail> insufficientStock(InsufficientStockException exception) {
        ProblemDetail problem = problemDetail(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "insufficient_stock",
                exception.getMessage()
        );
        problem.setProperty("items", exception.getShortages().stream()
                .map(shortage -> Map.<String, Object>of(
                        "productId", shortage.productId(),
                        "requested", shortage.requested(),
                        "available", shortage.available()
                ))
                .toList());
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(problem);
    }

    @ExceptionHandler(InventoryUnavailableException.class)
    ResponseEntity<ProblemDetail> inventoryUnavailable(InventoryUnavailableException exception) {
        ProblemDetail problem = problemDetail(
                HttpStatus.SERVICE_UNAVAILABLE,
                "inventory_unavailable",
                exception.getMessage()
        );
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header("Retry-After", "1")
                .body(problem);
    }

    @ExceptionHandler(InventoryContractException.class)
    ResponseEntity<ProblemDetail> inventoryContract(InventoryContractException exception) {
        return problem(
                HttpStatus.BAD_GATEWAY,
                "inventory_invalid_response",
                exception.getMessage()
        );
    }

    @ExceptionHandler(InventoryReservationConflictException.class)
    ResponseEntity<ProblemDetail> inventoryReservationConflict(
            InventoryReservationConflictException exception
    ) {
        return problem(
                HttpStatus.CONFLICT,
                "inventory_reservation_conflict",
                exception.getMessage()
        );
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> validation(MethodArgumentNotValidException exception) {
        String detail = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return problem(HttpStatus.BAD_REQUEST, "validation_error", detail);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ProblemDetail> constraintViolation(ConstraintViolationException exception) {
        String detail = exception.getConstraintViolations().stream()
                .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                .collect(Collectors.joining("; "));
        return problem(HttpStatus.BAD_REQUEST, "validation_error", detail);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ProblemDetail> handlerMethodValidation(HandlerMethodValidationException exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", "Invalid request parameter");
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    ResponseEntity<ProblemDetail> missingHeader(MissingRequestHeaderException exception) {
        String detail = "Idempotency-Key".equalsIgnoreCase(exception.getHeaderName())
                ? "Idempotency-Key header is required"
                : "Missing required request header: " + exception.getHeaderName();
        return problem(HttpStatus.BAD_REQUEST, "invalid_idempotency_key", detail);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ResponseEntity<ProblemDetail> missingParameter(MissingServletRequestParameterException exception) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "validation_error",
                "Missing required request parameter: " + exception.getParameterName()
        );
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadableBody(HttpMessageNotReadableException exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", "Malformed request body");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> typeMismatch(MethodArgumentTypeMismatchException exception) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "validation_error",
                "Invalid value for " + exception.getName()
        );
    }

    private ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String detail) {
        return ResponseEntity.status(status).body(problemDetail(status, code, detail));
    }

    private ProblemDetail problemDetail(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }
}
