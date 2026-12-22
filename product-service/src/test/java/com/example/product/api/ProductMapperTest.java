package com.example.product.api;

import com.example.product.api.dto.AdjustStockRequest;
import com.example.product.api.dto.CreateProductRequest;
import com.example.product.api.dto.CreateReservationRequest;
import com.example.product.api.dto.ProductPageResponse;
import com.example.product.api.dto.ProductResponse;
import com.example.product.api.dto.ProductStockResponse;
import com.example.product.api.dto.ReservationItemRequest;
import com.example.product.api.dto.ReservationResponse;
import com.example.product.api.dto.SetStockRequest;
import com.example.product.api.dto.UpdateProductRequest;
import com.example.product.application.AdjustStockCommand;
import com.example.product.application.CreateProductCommand;
import com.example.product.application.ProductPageResult;
import com.example.product.application.ProductResult;
import com.example.product.application.ReservationResult;
import com.example.product.application.ReserveStockCommand;
import com.example.product.application.SetStockCommand;
import com.example.product.application.StockResult;
import com.example.product.application.UpdateProductCommand;
import com.example.product.domain.ReservationStatus;
import com.example.product.domain.StockAdjustmentType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductMapperTest {

    private static final UUID SELLER_ID = UUID.fromString("77777777-7777-4777-8777-777777777777");

    private final ProductMapper mapper = new ProductMapper();

    @Test
    void mapsCreateRequestToCommandWithDefaultActiveFlag() {
        CreateProductRequest request = new CreateProductRequest(
                "COFFEE",
                SELLER_ID,
                "Coffee",
                "Roasted coffee beans",
                new BigDecimal("21.25"),
                "USD",
                null,
                5,
                2
        );

        CreateProductCommand command = mapper.toCommand(request);

        assertEquals("COFFEE", command.sku());
        assertEquals(SELLER_ID, command.sellerId());
        assertEquals("Coffee", command.name());
        assertEquals("Roasted coffee beans", command.description());
        assertEquals(0, new BigDecimal("21.25").compareTo(command.unitPrice()));
        assertEquals("USD", command.currency());
        assertTrue(command.active());
        assertEquals(5, command.initialQuantity());
        assertEquals(2, command.lowStockThreshold());
    }

    @Test
    void mapsCreateRequestWithExplicitInactiveFlag() {
        CreateProductRequest request = new CreateProductRequest(
                "COFFEE",
                SELLER_ID,
                "Coffee",
                null,
                new BigDecimal("21.25"),
                "USD",
                false,
                null,
                null
        );

        CreateProductCommand command = mapper.toCommand(request);

        assertFalse(command.active());
    }

    @Test
    void mapsUpdateRequestToCommand() {
        UpdateProductRequest request = new UpdateProductRequest(
                "Tea",
                "Green tea",
                new BigDecimal("9.50"),
                "USD",
                true,
                4,
                3L
        );

        UpdateProductCommand command = mapper.toCommand(request);

        assertEquals("Tea", command.name());
        assertEquals("Green tea", command.description());
        assertEquals(0, new BigDecimal("9.50").compareTo(command.unitPrice()));
        assertEquals("USD", command.currency());
        assertTrue(command.active());
        assertEquals(4, command.lowStockThreshold());
        assertEquals(3L, command.version());
    }

    @Test
    void mapsSetStockRequestToCommand() {
        SetStockCommand command = mapper.toCommand(new SetStockRequest(15, "Stocktake", 4L));

        assertEquals(15, command.onHand());
        assertEquals("Stocktake", command.reason());
        assertEquals(4L, command.stockVersion());
    }

    @Test
    void mapsAdjustStockRequestToCommand() {
        AdjustStockCommand command = mapper.toCommand(
                new AdjustStockRequest(-2, StockAdjustmentType.DAMAGE, "Broken item")
        );

        assertEquals(-2, command.delta());
        assertEquals(StockAdjustmentType.DAMAGE, command.type());
        assertEquals("Broken item", command.reason());
    }

    @Test
    void mapsCreateReservationRequestToCommand() {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        CreateReservationRequest request = new CreateReservationRequest(
                orderId,
                List.of(new ReservationItemRequest(productId, 3))
        );

        ReserveStockCommand command = mapper.toCommand(request);

        assertEquals(orderId, command.orderId());
        assertEquals(1, command.items().size());
        assertEquals(productId, command.items().getFirst().productId());
        assertEquals(3, command.items().getFirst().quantity());
    }

    @Test
    void mapsResultToResponse() {
        UUID id = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-08T12:00:00Z");
        ProductResult result = new ProductResult(
                id,
                "COFFEE",
                SELLER_ID,
                "Coffee",
                "Roasted coffee beans",
                new BigDecimal("21.25"),
                "USD",
                true,
                8,
                2,
                false,
                7L,
                2L,
                createdAt,
                createdAt
        );

        ProductResponse response = mapper.toResponse(result);

        assertEquals(id, response.id());
        assertEquals("COFFEE", response.sku());
        assertEquals(SELLER_ID, response.sellerId());
        assertEquals("Coffee", response.name());
        assertEquals("Roasted coffee beans", response.description());
        assertEquals(0, new BigDecimal("21.25").compareTo(response.unitPrice()));
        assertEquals("USD", response.currency());
        assertTrue(response.active());
        assertEquals(8, response.availableQuantity());
        assertEquals(2, response.lowStockThreshold());
        assertFalse(response.lowStock());
        assertEquals(7L, response.stockVersion());
        assertEquals(2L, response.version());
        assertEquals(createdAt, response.createdAt());
        assertEquals(createdAt, response.updatedAt());
    }

    @Test
    void mapsPageResultToResponse() {
        ProductResult result = new ProductResult(
                UUID.randomUUID(),
                "COFFEE",
                SELLER_ID,
                "Coffee",
                null,
                new BigDecimal("21.25"),
                "USD",
                true,
                0,
                null,
                false,
                0L,
                0L,
                Instant.now(),
                Instant.now()
        );
        ProductPageResult page = new ProductPageResult(List.of(result), 1, 20, 21, 2);

        ProductPageResponse response = mapper.toResponse(page);

        assertEquals(1, response.items().size());
        assertEquals(1, response.page());
        assertEquals(20, response.size());
        assertEquals(21, response.totalElements());
        assertEquals(2, response.totalPages());
    }

    @Test
    void mapsStockResultToResponse() {
        UUID productId = UUID.randomUUID();
        Instant updatedAt = Instant.parse("2026-12-10T12:00:00Z");
        StockResult result = new StockResult(productId, 12, 4, 8, 10, true, 3L, updatedAt);

        ProductStockResponse response = mapper.toResponse(result);

        assertEquals(productId, response.productId());
        assertEquals(12, response.onHand());
        assertEquals(4, response.reserved());
        assertEquals(8, response.available());
        assertEquals(10, response.lowStockThreshold());
        assertTrue(response.lowStock());
        assertEquals(3L, response.stockVersion());
        assertEquals(updatedAt, response.updatedAt());
    }

    @Test
    void mapsReservationResultToResponse() {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        Instant expiresAt = Instant.parse("2026-12-10T13:00:00Z");
        Instant createdAt = Instant.parse("2026-12-10T12:30:00Z");
        Instant updatedAt = Instant.parse("2026-12-10T12:31:00Z");
        ReservationResult result = new ReservationResult(
                orderId,
                ReservationStatus.CONFIRMED,
                List.of(new ReservationResult.ReservationItemResult(productId, 2)),
                expiresAt,
                true,
                createdAt,
                updatedAt,
                false
        );

        ReservationResponse response = mapper.toResponse(result);

        assertEquals(orderId, response.orderId());
        assertEquals("CONFIRMED", response.status());
        assertEquals(1, response.items().size());
        assertEquals(productId, response.items().getFirst().productId());
        assertEquals(2, response.items().getFirst().quantity());
        assertEquals(expiresAt, response.expiresAt());
        assertTrue(response.confirmedLate());
        assertEquals(createdAt, response.createdAt());
        assertEquals(updatedAt, response.updatedAt());
    }
}
