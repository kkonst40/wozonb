package com.example.seller.api;

import com.example.seller.application.DuplicateEmailException;
import com.example.seller.application.InvalidCredentialsException;
import com.example.seller.application.InvalidCurrentPasswordException;
import com.example.seller.application.InvalidRefreshTokenException;
import com.example.seller.application.InvalidSellerException;
import com.example.seller.application.SellerNotFoundException;
import com.example.seller.config.SellerUnauthorizedException;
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
public class SellerExceptionHandler {

    @ExceptionHandler(SellerNotFoundException.class)
    ResponseEntity<ProblemDetail> sellerNotFound(SellerNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "seller_not_found", exception.getMessage());
    }

    @ExceptionHandler(DuplicateEmailException.class)
    ResponseEntity<ProblemDetail> duplicateEmail(DuplicateEmailException exception) {
        return problem(HttpStatus.CONFLICT, "duplicate_email", exception.getMessage());
    }

    @ExceptionHandler(InvalidSellerException.class)
    ResponseEntity<ProblemDetail> invalidSeller(InvalidSellerException exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", exception.getMessage());
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    ResponseEntity<ProblemDetail> invalidCredentials(InvalidCredentialsException exception) {
        return problem(HttpStatus.UNAUTHORIZED, "invalid_credentials", exception.getMessage());
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    ResponseEntity<ProblemDetail> invalidRefreshToken(InvalidRefreshTokenException exception) {
        return problem(HttpStatus.UNAUTHORIZED, "invalid_refresh_token", exception.getMessage());
    }

    @ExceptionHandler(InvalidCurrentPasswordException.class)
    ResponseEntity<ProblemDetail> invalidCurrentPassword(
            InvalidCurrentPasswordException exception
    ) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "invalid_current_password",
                exception.getMessage()
        );
    }

    @ExceptionHandler(SellerUnauthorizedException.class)
    ResponseEntity<ProblemDetail> unauthorized(SellerUnauthorizedException exception) {
        return problem(HttpStatus.UNAUTHORIZED, "unauthorized", exception.getMessage());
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
