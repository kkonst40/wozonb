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
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class ProductExceptionHandlerTest {

    private final ProductExceptionHandler handler = new ProductExceptionHandler();

    @Test
    void mapsNotFoundToProductNotFound() {
        ResponseEntity<ProblemDetail> response = handler.productNotFound(
                new ProductNotFoundException(UUID.randomUUID())
        );

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals("product_not_found", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsDuplicateSkuToConflict() {
        ResponseEntity<ProblemDetail> response = handler.duplicateSku(
                new DuplicateSkuException("COFFEE")
        );

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("duplicate_sku", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsVersionConflictToConflict() {
        ResponseEntity<ProblemDetail> response = handler.versionConflict(
                new ProductVersionConflictException(UUID.randomUUID())
        );

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("product_version_conflict", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsInvalidProductToBadRequest() {
        ResponseEntity<ProblemDetail> response = handler.invalidProduct(
                new InvalidProductException("invalid")
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsInvalidStockOperationToBadRequest() {
        ResponseEntity<ProblemDetail> response = handler.invalidStockOperation(
                new InvalidStockOperationException("bad delta")
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsInvalidIdempotencyKeyToBadRequest() {
        ResponseEntity<ProblemDetail> response = handler.invalidIdempotencyKey(
                new InvalidIdempotencyKeyException("Idempotency-Key header is required")
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("invalid_idempotency_key", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsIdempotencyConflictToConflict() {
        ResponseEntity<ProblemDetail> response = handler.idempotencyConflict(
                new StockIdempotencyConflictException("key-1")
        );

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("idempotency_conflict", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsInsufficientStockToConflictWithItems() {
        UUID productId = UUID.randomUUID();
        ResponseEntity<ProblemDetail> response = handler.insufficientStock(
                new InsufficientStockException(List.of(
                        new InsufficientStockException.StockShortage(productId, 5, 2)
                ))
        );

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("insufficient_stock", response.getBody().getProperties().get("code"));
        assertEquals(
                List.of(Map.of(
                        "productId", productId,
                        "requested", 5,
                        "available", 2
                )),
                response.getBody().getProperties().get("items")
        );
    }

    @Test
    void mapsStockVersionConflict() {
        UUID productId = UUID.randomUUID();
        ResponseEntity<ProblemDetail> response = handler.stockVersionConflict(
                new StockVersionConflictException(productId, 7)
        );

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("stock_version_conflict", response.getBody().getProperties().get("code"));
        assertEquals(7L, response.getBody().getProperties().get("currentStockVersion"));
    }

    @Test
    void mapsStockBelowReserved() {
        ResponseEntity<ProblemDetail> response = handler.stockBelowReserved(
                new StockBelowReservedException(UUID.randomUUID(), 3, 4)
        );

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("stock_below_reserved", response.getBody().getProperties().get("code"));
        assertEquals(3, response.getBody().getProperties().get("requestedOnHand"));
        assertEquals(4, response.getBody().getProperties().get("reserved"));
    }

    @Test
    void mapsProductNotAvailable() {
        UUID productId = UUID.randomUUID();
        ResponseEntity<ProblemDetail> response = handler.productNotAvailable(
                new ProductNotAvailableException(productId)
        );

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("product_not_available", response.getBody().getProperties().get("code"));
        assertEquals(productId, response.getBody().getProperties().get("productId"));
    }

    @Test
    void mapsReservationNotFound() {
        ResponseEntity<ProblemDetail> response = handler.reservationNotFound(
                new ReservationNotFoundException(UUID.randomUUID())
        );

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals("reservation_not_found", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsExpiredReservation() {
        ResponseEntity<ProblemDetail> response = handler.reservationConflict(
                new ReservationConflictException(UUID.randomUUID(), ReservationStatus.EXPIRED)
        );

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("reservation_expired", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsReleasedReservationConflictWithDetails() {
        UUID orderId = UUID.randomUUID();
        ResponseEntity<ProblemDetail> response = handler.reservationConflict(
                new ReservationConflictException(orderId, ReservationStatus.RELEASED)
        );

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("reservation_conflict", response.getBody().getProperties().get("code"));
        assertEquals(orderId, response.getBody().getProperties().get("orderId"));
        assertEquals("RELEASED", response.getBody().getProperties().get("status"));
    }

    @Test
    void mapsStockNotInitializedToInternalServerError() {
        ResponseEntity<ProblemDetail> response = handler.stockNotInitialized(
                new StockNotInitializedException(UUID.randomUUID())
        );

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals("stock_not_initialized", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsStockInconsistencyToInternalServerError() {
        ResponseEntity<ProblemDetail> response = handler.stockInconsistency(
                new StockInconsistencyException("inconsistent stock")
        );

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals("stock_inconsistency", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsUnknownSellerToNotFound() {
        ResponseEntity<ProblemDetail> response = handler.sellerNotFound(
                new SellerNotFoundException(UUID.randomUUID())
        );

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals("seller_not_found", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsUnavailableSellerDirectoryToServiceUnavailable() {
        ResponseEntity<ProblemDetail> response = handler.sellerDirectoryUnavailable(
                new SellerDirectoryUnavailableException("seller down")
        );

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals("seller_directory_unavailable", response.getBody().getProperties().get("code"));
        assertEquals("1", response.getHeaders().getFirst("Retry-After"));
    }

    @Test
    void mapsSellerDirectoryContractErrorToBadGateway() {
        ResponseEntity<ProblemDetail> response = handler.sellerDirectoryContract(
                new SellerDirectoryContractException("bad response")
        );

        assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
        assertEquals(
                "seller_directory_invalid_response",
                response.getBody().getProperties().get("code")
        );
    }

    @Test
    void mapsMethodArgumentNotValidToBadRequestWithFieldErrors() {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "request");
        bindingResult.addError(new FieldError(
                "request",
                "name",
                null,
                false,
                null,
                null,
                "must not be blank"
        ));
        MethodArgumentNotValidException exception = new MethodArgumentNotValidException(
                mock(MethodParameter.class),
                bindingResult
        );

        ResponseEntity<ProblemDetail> response = handler.validation(exception);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
        assertTrue(response.getBody().getDetail().contains("name: must not be blank"));
    }

    @Test
    void mapsConstraintViolationToBadRequest() {
        ResponseEntity<ProblemDetail> response = handler.constraintViolation(
                new ConstraintViolationException(Set.of())
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsHandlerMethodValidationToBadRequest() {
        ResponseEntity<ProblemDetail> response = handler.handlerMethodValidation(
                mock(HandlerMethodValidationException.class)
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsUnreadableBodyToBadRequest() {
        ResponseEntity<ProblemDetail> response = handler.unreadableBody(
                new HttpMessageNotReadableException("bad json", mock(HttpInputMessage.class))
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsArgumentTypeMismatchToBadRequest() {
        ResponseEntity<ProblemDetail> response = handler.typeMismatch(
                new MethodArgumentTypeMismatchException(
                        "not-a-uuid",
                        UUID.class,
                        "productId",
                        null,
                        null
                )
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
        assertTrue(response.getBody().getDetail().contains("productId"));
    }

    @Test
    void mapsOptimisticLockingFailureToVersionConflict() {
        ResponseEntity<ProblemDetail> response = handler.optimisticLock(
                new OptimisticLockingFailureException("concurrent update")
        );

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("product_version_conflict", response.getBody().getProperties().get("code"));
    }
}
