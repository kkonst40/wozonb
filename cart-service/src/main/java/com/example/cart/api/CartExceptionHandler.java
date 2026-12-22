package com.example.cart.api;

import com.example.cart.application.CartCurrencyConflictException;
import com.example.cart.application.CartItemLimitExceededException;
import com.example.cart.application.CartQuantityExceededException;
import com.example.cart.application.InvalidCartException;
import com.example.cart.config.CartUnauthorizedException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.stream.Collectors;

@RestControllerAdvice
public class CartExceptionHandler {

    @ExceptionHandler(CartUnauthorizedException.class)
    ResponseEntity<ProblemDetail> unauthorized(CartUnauthorizedException exception) {
        return problem(HttpStatus.UNAUTHORIZED, "unauthorized", exception.getMessage());
    }

    @ExceptionHandler(InvalidCartException.class)
    ResponseEntity<ProblemDetail> invalidCart(InvalidCartException exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", exception.getMessage());
    }

    @ExceptionHandler(CartCurrencyConflictException.class)
    ResponseEntity<ProblemDetail> currencyConflict(CartCurrencyConflictException exception) {
        return problem(HttpStatus.CONFLICT, "cart_currency_conflict", exception.getMessage());
    }

    @ExceptionHandler(CartQuantityExceededException.class)
    ResponseEntity<ProblemDetail> quantityExceeded(CartQuantityExceededException exception) {
        return problem(HttpStatus.CONFLICT, "cart_quantity_exceeded", exception.getMessage());
    }

    @ExceptionHandler(CartItemLimitExceededException.class)
    ResponseEntity<ProblemDetail> itemLimitExceeded(CartItemLimitExceededException exception) {
        return problem(HttpStatus.CONFLICT, "cart_item_limit_exceeded", exception.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> validation(MethodArgumentNotValidException exception) {
        String detail = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return problem(
                HttpStatus.BAD_REQUEST,
                "validation_error",
                detail.isBlank() ? "Invalid request" : detail
        );
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ProblemDetail> constraintViolation(ConstraintViolationException exception) {
        String detail = exception.getConstraintViolations().stream()
                .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                .collect(Collectors.joining("; "));
        return problem(
                HttpStatus.BAD_REQUEST,
                "validation_error",
                detail.isBlank() ? "Invalid request" : detail
        );
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ProblemDetail> handlerMethodValidation(HandlerMethodValidationException exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", "Invalid request parameter");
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
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return ResponseEntity.status(status).body(problem);
    }
}
