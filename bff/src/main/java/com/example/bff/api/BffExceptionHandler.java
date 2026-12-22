package com.example.bff.api;

import com.example.bff.application.BffConflictException;
import com.example.bff.application.BffInvalidIdempotencyKeyException;
import com.example.bff.application.BffNotFoundException;
import com.example.bff.application.BffUnauthorizedException;
import com.example.bff.application.BffValidationException;
import com.example.bff.upstream.UpstreamFailureException;
import com.example.bff.upstream.UpstreamHttpException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.util.stream.Collectors;

@RestControllerAdvice
public class BffExceptionHandler {

    @ExceptionHandler(BffUnauthorizedException.class)
    ResponseEntity<ProblemDetail> unauthorized(BffUnauthorizedException exception) {
        return problem(HttpStatus.UNAUTHORIZED, "unauthorized", exception.getMessage());
    }

    @ExceptionHandler(BffValidationException.class)
    ResponseEntity<ProblemDetail> validation(BffValidationException exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", exception.getMessage());
    }

    @ExceptionHandler(BffInvalidIdempotencyKeyException.class)
    ResponseEntity<ProblemDetail> invalidIdempotencyKey(BffInvalidIdempotencyKeyException exception) {
        return problem(HttpStatus.BAD_REQUEST, "invalid_idempotency_key", exception.getMessage());
    }

    @ExceptionHandler(BffNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(BffNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, exception.code(), exception.getMessage());
    }

    @ExceptionHandler(BffConflictException.class)
    ResponseEntity<ProblemDetail> conflict(BffConflictException exception) {
        return problem(HttpStatus.CONFLICT, exception.code(), exception.getMessage());
    }

    @ExceptionHandler(UpstreamHttpException.class)
    ResponseEntity<ProblemDetail> upstreamClientError(UpstreamHttpException exception) {
        return problem(exception.status(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler(UpstreamFailureException.class)
    ResponseEntity<ProblemDetail> upstreamFailure(UpstreamFailureException exception) {
        return switch (exception.kind()) {
            case UNAVAILABLE -> problem(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "upstream_unavailable",
                    exception.getMessage()
            );
            case TIMEOUT -> problem(
                    HttpStatus.GATEWAY_TIMEOUT,
                    "upstream_timeout",
                    exception.getMessage()
            );
            case UPSTREAM_ERROR, INVALID_RESPONSE -> problem(
                    HttpStatus.BAD_GATEWAY,
                    "upstream_error",
                    exception.getMessage()
            );
        };
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> methodArgumentNotValid(MethodArgumentNotValidException exception) {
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

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> typeMismatch(MethodArgumentTypeMismatchException exception) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "validation_error",
                "Invalid value for " + exception.getName()
        );
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadableBody(HttpMessageNotReadableException exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", "Malformed request body");
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    ResponseEntity<ProblemDetail> missingHeader(MissingRequestHeaderException exception) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "validation_error",
                "Missing request header: " + exception.getHeaderName()
        );
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ProblemDetail> uploadTooLarge(MaxUploadSizeExceededException exception) {
        return problem(HttpStatus.PAYLOAD_TOO_LARGE, "media_too_large", "Image is too large");
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    ResponseEntity<ProblemDetail> missingPart(MissingServletRequestPartException exception) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "validation_error",
                "Missing request part: " + exception.getRequestPartName()
        );
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ProblemDetail> multipart(MultipartException exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", "Invalid multipart request");
    }

    private ResponseEntity<ProblemDetail> problem(int status, String code, String detail) {
        HttpStatus resolved = HttpStatus.resolve(status);
        HttpStatus effective = resolved == null ? HttpStatus.BAD_REQUEST : resolved;
        return problem(effective, code, detail);
    }

    private ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return ResponseEntity.status(status).body(problem);
    }
}
