package com.example.order.api;

import com.example.order.api.dto.SellerOrderDetailResponse;
import com.example.order.api.dto.SellerOrderPageResponse;
import com.example.order.api.dto.SellerRevenueResponse;
import com.example.order.application.SellerOrderDetailResult;
import com.example.order.application.SellerOrderItemResult;
import com.example.order.application.SellerOrderPageResult;
import com.example.order.application.SellerOrderSummaryResult;
import com.example.order.application.SellerRevenueCurrencyResult;
import com.example.order.application.SellerRevenueResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SellerOrderMapperTest {

    private final SellerOrderMapper mapper = new SellerOrderMapper();

    @Test
    void mapsSellerOrderPage() {
        UUID orderId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-01T10:00:00Z");
        SellerOrderPageResult result = new SellerOrderPageResult(
                List.of(new SellerOrderSummaryResult(
                        orderId,
                        "PENDING",
                        "USD",
                        createdAt,
                        "PAYMENT_TIMEOUT",
                        2,
                        3,
                        new BigDecimal("51.00")
                )),
                1,
                10,
                11,
                2
        );

        SellerOrderPageResponse response = mapper.toResponse(result);

        assertEquals(1, response.items().size());
        var item = response.items().getFirst();
        assertEquals(orderId, item.orderId());
        assertEquals("PENDING", item.status());
        assertEquals("USD", item.currency());
        assertEquals(createdAt, item.createdAt());
        assertEquals("PAYMENT_TIMEOUT", item.cancellationReason());
        assertEquals(2, item.itemCount());
        assertEquals(3, item.totalQuantity());
        assertEquals(new BigDecimal("51.00"), item.sellerTotalAmount());
        assertEquals(1, response.page());
        assertEquals(10, response.size());
        assertEquals(11, response.totalElements());
        assertEquals(2, response.totalPages());
    }

    @Test
    void mapsSellerOrderDetail() {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-01T10:00:00Z");
        SellerOrderDetailResult result = new SellerOrderDetailResult(
                orderId,
                "CONFIRMED",
                "EUR",
                createdAt,
                null,
                1,
                2,
                new BigDecimal("42.50"),
                List.of(new SellerOrderItemResult(
                        1,
                        productId,
                        "Coffee",
                        2,
                        new BigDecimal("21.25"),
                        new BigDecimal("42.50")
                ))
        );

        SellerOrderDetailResponse response = mapper.toResponse(result);

        assertEquals(orderId, response.orderId());
        assertEquals("CONFIRMED", response.status());
        assertEquals("EUR", response.currency());
        assertEquals(createdAt, response.createdAt());
        assertEquals(1, response.itemCount());
        assertEquals(2, response.totalQuantity());
        assertEquals(new BigDecimal("42.50"), response.sellerTotalAmount());
        assertEquals(1, response.items().size());
        assertEquals(1, response.items().getFirst().lineNumber());
        assertEquals(productId, response.items().getFirst().productId());
        assertEquals("Coffee", response.items().getFirst().productName());
        assertEquals(2, response.items().getFirst().quantity());
        assertEquals(new BigDecimal("21.25"), response.items().getFirst().unitPrice());
        assertEquals(new BigDecimal("42.50"), response.items().getFirst().lineTotal());
    }

    @Test
    void mapsSellerRevenue() {
        SellerRevenueResult result = new SellerRevenueResult(List.of(
                new SellerRevenueCurrencyResult(
                        "USD",
                        new BigDecimal("42.50"),
                        1,
                        new BigDecimal("21.25"),
                        2,
                        3
                )
        ));

        SellerRevenueResponse response = mapper.toResponse(result);

        assertEquals(1, response.items().size());
        var item = response.items().getFirst();
        assertEquals("USD", item.currency());
        assertEquals(new BigDecimal("42.50"), item.confirmedRevenue());
        assertEquals(1, item.confirmedOrders());
        assertEquals(new BigDecimal("21.25"), item.pendingAmount());
        assertEquals(2, item.pendingOrders());
        assertEquals(3, item.cancelledOrders());
    }
}
