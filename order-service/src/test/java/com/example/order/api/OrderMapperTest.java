package com.example.order.api;

import com.example.order.api.dto.CreateOrderItemRequest;
import com.example.order.api.dto.CreateOrderRequest;
import com.example.order.api.dto.OrderPageResponse;
import com.example.order.api.dto.OrderResponse;
import com.example.order.application.CreateOrderCommand;
import com.example.order.application.CreateOrderItemCommand;
import com.example.order.application.OrderItemResult;
import com.example.order.application.OrderPageResult;
import com.example.order.application.OrderResult;
import com.example.order.application.OrderSummaryResult;
import com.example.order.catalog.StubProductCatalog;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OrderMapperTest {

    private final OrderMapper orderMapper = new OrderMapper();

    @Test
    void mapsWebRequestToCommandWithoutWebTypes() {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = StubProductCatalog.COFFEE_ID;
        CreateOrderRequest request = new CreateOrderRequest(
                customerId,
                paymentMethodId,
                "USD",
                List.of(new CreateOrderItemRequest(productId, 2))
        );

        CreateOrderCommand command = orderMapper.toCommand(request);

        assertEquals(customerId, command.customerId());
        assertEquals(paymentMethodId, command.paymentMethodId());
        assertEquals("USD", command.currency());
        assertEquals(1, command.items().size());
        CreateOrderItemCommand item = command.items().getFirst();
        assertEquals(productId, item.productId());
        assertEquals(2, item.quantity());
    }

    @Test
    void mapsApplicationResultToWebResponse() {
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-11-28T12:00:00Z");
        OrderResult result = new OrderResult(
                orderId,
                customerId,
                paymentMethodId,
                "PENDING",
                "USD",
                new BigDecimal("8.50"),
                createdAt,
                null,
                List.of(new OrderItemResult(1, productId, "Coffee", 2, new BigDecimal("4.25")))
        );

        OrderResponse response = orderMapper.toResponse(result);

        assertEquals(orderId, response.id());
        assertEquals(customerId, response.customerId());
        assertEquals(paymentMethodId, response.paymentMethodId());
        assertEquals("PENDING", response.status());
        assertEquals("USD", response.currency());
        assertEquals(new BigDecimal("8.50"), response.totalAmount());
        assertEquals(createdAt, response.createdAt());
        assertEquals(1, response.items().size());
        assertEquals(productId, response.items().getFirst().productId());
        assertEquals("Coffee", response.items().getFirst().productName());
    }

    @Test
    void mapsOrderPageResultWithoutItems() {
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-01T10:00:00Z");
        OrderPageResult result = new OrderPageResult(
                List.of(new OrderSummaryResult(
                        orderId,
                        customerId,
                        paymentMethodId,
                        "CANCELLED",
                        "USD",
                        new BigDecimal("8.50"),
                        createdAt,
                        "PAYMENT_TIMEOUT"
                )),
                1,
                20,
                21,
                2
        );

        OrderPageResponse response = orderMapper.toResponse(result);

        assertEquals(1, response.items().size());
        var item = response.items().getFirst();
        assertEquals(orderId, item.id());
        assertEquals(customerId, item.customerId());
        assertEquals(paymentMethodId, item.paymentMethodId());
        assertEquals("CANCELLED", item.status());
        assertEquals("USD", item.currency());
        assertEquals(new BigDecimal("8.50"), item.totalAmount());
        assertEquals(createdAt, item.createdAt());
        assertEquals("PAYMENT_TIMEOUT", item.cancellationReason());
        assertEquals(1, response.page());
        assertEquals(20, response.size());
        assertEquals(21, response.totalElements());
        assertEquals(2, response.totalPages());
    }
}
