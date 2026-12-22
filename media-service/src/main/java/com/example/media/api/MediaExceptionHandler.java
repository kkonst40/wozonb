package com.example.media.api;

import com.example.media.application.MediaErrors;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.util.stream.Collectors;

@RestControllerAdvice
public class MediaExceptionHandler {

    @ExceptionHandler(MediaErrors.NotFound.class)
    ResponseEntity<ProblemDetail> notFound(MediaErrors.NotFound exception) {
        return problem(HttpStatus.NOT_FOUND, "media_not_found", exception.getMessage());
    }

    @ExceptionHandler(MediaErrors.InvalidImage.class)
    ResponseEntity<ProblemDetail> invalidImage(MediaErrors.InvalidImage exception) {
        return problem(HttpStatus.BAD_REQUEST, "invalid_image", exception.getMessage());
    }

    @ExceptionHandler(MediaErrors.UnsupportedType.class)
    ResponseEntity<ProblemDetail> unsupportedType(MediaErrors.UnsupportedType exception) {
        return problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported_media_type", exception.getMessage());
    }

    @ExceptionHandler(MediaErrors.TooLarge.class)
    ResponseEntity<ProblemDetail> tooLarge(MediaErrors.TooLarge exception) {
        return problem(HttpStatus.PAYLOAD_TOO_LARGE, "media_too_large", exception.getMessage());
    }

    @ExceptionHandler(MediaErrors.LimitExceeded.class)
    ResponseEntity<ProblemDetail> limitExceeded(MediaErrors.LimitExceeded exception) {
        return problem(HttpStatus.CONFLICT, "media_limit_exceeded", exception.getMessage());
    }

    @ExceptionHandler(MediaErrors.ReorderConflict.class)
    ResponseEntity<ProblemDetail> reorderConflict(MediaErrors.ReorderConflict exception) {
        return problem(HttpStatus.CONFLICT, "media_order_conflict", exception.getMessage());
    }

    @ExceptionHandler(MediaErrors.InvalidRequest.class)
    ResponseEntity<ProblemDetail> invalidRequest(MediaErrors.InvalidRequest exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", exception.getMessage());
    }

    @ExceptionHandler(MediaErrors.StorageUnavailable.class)
    ResponseEntity<ProblemDetail> storageUnavailable(MediaErrors.StorageUnavailable exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header("Retry-After", "1")
                .body(problemDetail(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "storage_unavailable",
                        exception.getMessage()
                ));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ProblemDetail> maxUploadSize(MaxUploadSizeExceededException exception) {
        return problem(HttpStatus.PAYLOAD_TOO_LARGE, "media_too_large", "Image is too large");
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ProblemDetail> multipart(MultipartException exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", "Invalid multipart request");
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    ResponseEntity<ProblemDetail> missingPart(MissingServletRequestPartException exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", "Missing file part: " + exception.getRequestPartName());
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ResponseEntity<ProblemDetail> missingParameter(MissingServletRequestParameterException exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", "Missing request parameter: " + exception.getParameterName());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> validation(MethodArgumentNotValidException exception) {
        String detail = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return problem(HttpStatus.BAD_REQUEST, "validation_error", detail.isBlank() ? "Invalid request" : detail);
    }

    @ExceptionHandler({
            HandlerMethodValidationException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class
    })
    ResponseEntity<ProblemDetail> invalidInput(Exception exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", "Invalid request");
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
