package com.example.order.api;

import com.example.order.application.IdempotencyConflictException;
import com.example.order.application.InvalidIdempotencyKeyException;
import com.example.order.application.InvalidOrderException;
import com.example.order.application.OrderNotFoundException;
import com.example.order.catalog.ProductCatalogContractException;
import com.example.order.catalog.ProductCatalogUnavailableException;
import com.example.order.inventory.InsufficientStockException;
import com.example.order.inventory.InventoryContractException;
import com.example.order.inventory.InventoryReservationConflictException;
import com.example.order.inventory.InventoryShortage;
import com.example.order.inventory.InventoryUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OrderExceptionHandlerTest {

    private final OrderExceptionHandler handler = new OrderExceptionHandler();

    @Test
    void mapsCatalogUnavailableToServiceUnavailable() {
        ResponseEntity<ProblemDetail> response = handler.catalogUnavailable(
                new ProductCatalogUnavailableException("catalog is down")
        );

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals("1", response.getHeaders().getFirst("Retry-After"));
        assertEquals("catalog_unavailable", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsCatalogContractErrorToBadGateway() {
        ResponseEntity<ProblemDetail> response = handler.catalogContract(
                new ProductCatalogContractException("invalid response")
        );

        assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
        assertEquals("catalog_invalid_response", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsInsufficientStockToUnprocessableEntity() {
        UUID productId = UUID.randomUUID();
        ResponseEntity<ProblemDetail> response = handler.insufficientStock(
                new InsufficientStockException(List.of(
                        new InventoryShortage(productId, 5, 2)
                ))
        );

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.getStatusCode());
        assertEquals("insufficient_stock", response.getBody().getProperties().get("code"));
        assertEquals(
                List.of(Map.of("productId", productId, "requested", 5, "available", 2)),
                response.getBody().getProperties().get("items")
        );
    }

    @Test
    void mapsInventoryUnavailableToServiceUnavailable() {
        ResponseEntity<ProblemDetail> response = handler.inventoryUnavailable(
                new InventoryUnavailableException("inventory is down")
        );

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals("1", response.getHeaders().getFirst("Retry-After"));
        assertEquals("inventory_unavailable", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsInventoryContractErrorToBadGateway() {
        ResponseEntity<ProblemDetail> response = handler.inventoryContract(
                new InventoryContractException("invalid response")
        );

        assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
        assertEquals("inventory_invalid_response", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsInventoryReservationConflict() {
        ResponseEntity<ProblemDetail> response = handler.inventoryReservationConflict(
                new InventoryReservationConflictException("reservation expired")
        );

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals(
                "inventory_reservation_conflict",
                response.getBody().getProperties().get("code")
        );
    }

    @Test
    void mapsOrderNotFoundToNotFound() {
        ResponseEntity<ProblemDetail> response = handler.orderNotFound(
                new OrderNotFoundException(UUID.randomUUID())
        );

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals("order_not_found", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsIdempotencyErrors() {
        ResponseEntity<ProblemDetail> conflict = handler.idempotencyConflict(
                new IdempotencyConflictException()
        );
        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
        assertEquals("idempotency_conflict", conflict.getBody().getProperties().get("code"));

        ResponseEntity<ProblemDetail> invalidKey = handler.invalidIdempotencyKey(
                new InvalidIdempotencyKeyException("key required")
        );
        assertEquals(HttpStatus.BAD_REQUEST, invalidKey.getStatusCode());
        assertEquals("invalid_idempotency_key", invalidKey.getBody().getProperties().get("code"));
    }

    @Test
    void mapsInvalidOrderToUnprocessableEntity() {
        ResponseEntity<ProblemDetail> response = handler.invalidOrder(
                new InvalidOrderException("unknown product")
        );

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.getStatusCode());
        assertEquals("invalid_order", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsMissingParameterToValidationError() {
        ResponseEntity<ProblemDetail> response = handler.missingParameter(
                new MissingServletRequestParameterException("sellerId", "UUID")
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
        assertEquals(
                "Missing required request parameter: sellerId",
                response.getBody().getDetail()
        );
    }
}
