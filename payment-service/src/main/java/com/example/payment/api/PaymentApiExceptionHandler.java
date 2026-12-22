package com.example.payment.api;

import com.example.payment.application.ManualReconciliationConflictException;
import com.example.payment.application.PaymentMethodBindingException;
import com.example.payment.application.PaymentMethodNotFoundException;
import com.example.payment.application.PaymentMethodStateException;
import com.example.payment.application.PaymentNotFoundException;
import jakarta.validation.ConstraintViolationException;
import com.example.payment.gateway.PermanentPaymentGatewayException;
import com.example.payment.gateway.TransientPaymentGatewayException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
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

@RestControllerAdvice
public class PaymentApiExceptionHandler {

    @ExceptionHandler(PaymentMethodNotFoundException.class)
    public ResponseEntity<Map<String, String>> notFound(PaymentMethodNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "not_found", exception.getMessage());
    }

    @ExceptionHandler(PaymentMethodBindingException.class)
    public ResponseEntity<Map<String, String>> binding(PaymentMethodBindingException exception) {
        return error(HttpStatus.CONFLICT, "binding_error", exception.getMessage());
    }

    @ExceptionHandler(PaymentMethodStateException.class)
    public ResponseEntity<Map<String, String>> methodState(PaymentMethodStateException exception) {
        return error(HttpStatus.CONFLICT, "payment_method_state_conflict", exception.getMessage());
    }

    @ExceptionHandler(PaymentNotFoundException.class)
    public ResponseEntity<Map<String, String>> paymentNotFound(PaymentNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "not_found", exception.getMessage());
    }

    @ExceptionHandler(ManualReconciliationConflictException.class)
    public ResponseEntity<Map<String, String>> manualReconciliationConflict(
            ManualReconciliationConflictException exception
    ) {
        return error(HttpStatus.CONFLICT, "manual_reconciliation_conflict", exception.getMessage());
    }

    @ExceptionHandler(AdminUnauthorizedException.class)
    public ResponseEntity<Map<String, String>> adminUnauthorized(AdminUnauthorizedException exception) {
        return error(HttpStatus.UNAUTHORIZED, "unauthorized", exception.getMessage());
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Map<String, String>> duplicate(DuplicateKeyException exception) {
        return error(HttpStatus.CONFLICT, "duplicate", "Payment method is already bound");
    }

    @ExceptionHandler(PermanentPaymentGatewayException.class)
    public ResponseEntity<Map<String, String>> permanentGateway(PermanentPaymentGatewayException exception) {
        return error(HttpStatus.BAD_REQUEST, "gateway_rejected", exception.getMessage());
    }

    @ExceptionHandler(TransientPaymentGatewayException.class)
    public ResponseEntity<Map<String, String>> transientGateway(TransientPaymentGatewayException exception) {
        return error(HttpStatus.SERVICE_UNAVAILABLE, "gateway_unavailable", exception.getMessage());
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Map<String, String>> missingParameter(
            MissingServletRequestParameterException exception
    ) {
        return error(
                HttpStatus.BAD_REQUEST,
                "invalid_request",
                "Missing required request parameter: " + exception.getParameterName()
        );
    }

    @ExceptionHandler({
            IllegalArgumentException.class,
            MethodArgumentNotValidException.class,
            MissingRequestHeaderException.class,
            ConstraintViolationException.class,
            HandlerMethodValidationException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class
    })
    public ResponseEntity<Map<String, String>> badRequest(Exception exception) {
        return error(HttpStatus.BAD_REQUEST, "invalid_request", exception.getMessage());
    }

    private ResponseEntity<Map<String, String>> error(
            HttpStatus status,
            String code,
            String message
    ) {
        return ResponseEntity.status(status).body(Map.of(
                "error", code,
                "message", message == null ? code : message
        ));
    }
}
