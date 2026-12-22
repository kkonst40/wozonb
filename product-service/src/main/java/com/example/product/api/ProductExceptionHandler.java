package com.example.product.api;

import com.example.product.application.DuplicateSkuException;
import com.example.product.application.InsufficientStockException;
import com.example.product.application.InvalidIdempotencyKeyException;
import com.example.product.application.InvalidProductException;
import com.example.product.application.InvalidStockOperationException;
import com.example.product.application.ProductNotAvailableException;
import com.example.product.application.ProductNotFoundException;
import com.example.product.application.ProductVersionConflictException;
import com.example.product.application.ReservationConflictException;
import com.example.product.application.ReservationNotFoundException;
import com.example.product.application.StockBelowReservedException;
import com.example.product.application.StockIdempotencyConflictException;
import com.example.product.application.StockInconsistencyException;
import com.example.product.application.StockNotInitializedException;
import com.example.product.application.StockVersionConflictException;
import com.example.product.domain.ReservationStatus;
import com.example.product.seller.SellerDirectoryContractException;
import com.example.product.seller.SellerDirectoryUnavailableException;
import com.example.product.seller.SellerNotFoundException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
public class ProductExceptionHandler {

    @ExceptionHandler(ProductNotFoundException.class)
    ResponseEntity<ProblemDetail> productNotFound(ProductNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "product_not_found", exception.getMessage());
    }

    @ExceptionHandler(SellerNotFoundException.class)
    ResponseEntity<ProblemDetail> sellerNotFound(SellerNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "seller_not_found", exception.getMessage());
    }

    @ExceptionHandler(SellerDirectoryUnavailableException.class)
    ResponseEntity<ProblemDetail> sellerDirectoryUnavailable(
            SellerDirectoryUnavailableException exception
    ) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header("Retry-After", "1")
                .body(problemDetail(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "seller_directory_unavailable",
                        exception.getMessage()
                ));
    }

    @ExceptionHandler(SellerDirectoryContractException.class)
    ResponseEntity<ProblemDetail> sellerDirectoryContract(
            SellerDirectoryContractException exception
    ) {
        return problem(
                HttpStatus.BAD_GATEWAY,
                "seller_directory_invalid_response",
                exception.getMessage()
        );
    }

    @ExceptionHandler(DuplicateSkuException.class)
    ResponseEntity<ProblemDetail> duplicateSku(DuplicateSkuException exception) {
        return problem(HttpStatus.CONFLICT, "duplicate_sku", exception.getMessage());
    }

    @ExceptionHandler(ProductVersionConflictException.class)
    ResponseEntity<ProblemDetail> versionConflict(ProductVersionConflictException exception) {
        return problem(HttpStatus.CONFLICT, "product_version_conflict", exception.getMessage());
    }

    @ExceptionHandler(InvalidProductException.class)
    ResponseEntity<ProblemDetail> invalidProduct(InvalidProductException exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", exception.getMessage());
    }

    @ExceptionHandler(InvalidStockOperationException.class)
    ResponseEntity<ProblemDetail> invalidStockOperation(InvalidStockOperationException exception) {
        return problem(HttpStatus.BAD_REQUEST, "validation_error", exception.getMessage());
    }

    @ExceptionHandler(InvalidIdempotencyKeyException.class)
    ResponseEntity<ProblemDetail> invalidIdempotencyKey(InvalidIdempotencyKeyException exception) {
        return problem(HttpStatus.BAD_REQUEST, "invalid_idempotency_key", exception.getMessage());
    }

    @ExceptionHandler(StockIdempotencyConflictException.class)
    ResponseEntity<ProblemDetail> idempotencyConflict(StockIdempotencyConflictException exception) {
        return problem(HttpStatus.CONFLICT, "idempotency_conflict", exception.getMessage());
    }

    @ExceptionHandler(StockVersionConflictException.class)
    ResponseEntity<ProblemDetail> stockVersionConflict(StockVersionConflictException exception) {
        ProblemDetail problem = problemDetail(
                HttpStatus.CONFLICT,
                "stock_version_conflict",
                exception.getMessage()
        );
        problem.setProperty("currentStockVersion", exception.getCurrentStockVersion());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(StockBelowReservedException.class)
    ResponseEntity<ProblemDetail> stockBelowReserved(StockBelowReservedException exception) {
        ProblemDetail problem = problemDetail(
                HttpStatus.CONFLICT,
                "stock_below_reserved",
                exception.getMessage()
        );
        problem.setProperty("requestedOnHand", exception.getRequestedOnHand());
        problem.setProperty("reserved", exception.getReserved());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(InsufficientStockException.class)
    ResponseEntity<ProblemDetail> insufficientStock(InsufficientStockException exception) {
        ProblemDetail problem = problemDetail(
                HttpStatus.CONFLICT,
                "insufficient_stock",
                exception.getMessage()
        );
        problem.setProperty("items", shortages(exception));
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(ProductNotAvailableException.class)
    ResponseEntity<ProblemDetail> productNotAvailable(ProductNotAvailableException exception) {
        ProblemDetail problem = problemDetail(
                HttpStatus.CONFLICT,
                "product_not_available",
                exception.getMessage()
        );
        problem.setProperty("productId", exception.getProductId());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(ReservationNotFoundException.class)
    ResponseEntity<ProblemDetail> reservationNotFound(ReservationNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "reservation_not_found", exception.getMessage());
    }

    @ExceptionHandler(ReservationConflictException.class)
    ResponseEntity<ProblemDetail> reservationConflict(ReservationConflictException exception) {
        String code = exception.getStatus() == ReservationStatus.EXPIRED
                ? "reservation_expired"
                : "reservation_conflict";
        ProblemDetail problem = problemDetail(HttpStatus.CONFLICT, code, exception.getMessage());
        problem.setProperty("orderId", exception.getOrderId());
        problem.setProperty("status", exception.getStatus().name());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(StockNotInitializedException.class)
    ResponseEntity<ProblemDetail> stockNotInitialized(StockNotInitializedException exception) {
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "stock_not_initialized", exception.getMessage());
    }

    @ExceptionHandler(StockInconsistencyException.class)
    ResponseEntity<ProblemDetail> stockInconsistency(StockInconsistencyException exception) {
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "stock_inconsistency", exception.getMessage());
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

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ProblemDetail> optimisticLock(OptimisticLockingFailureException exception) {
        return problem(
                HttpStatus.CONFLICT,
                "product_version_conflict",
                "Product was modified concurrently"
        );
    }

    private List<Map<String, Object>> shortages(InsufficientStockException exception) {
        return exception.getShortages().stream()
                .map(shortage -> Map.<String, Object>of(
                        "productId", shortage.productId(),
                        "requested", shortage.requested(),
                        "available", shortage.available()
                ))
                .toList();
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
