package com.example.order.application;

import com.example.order.domain.OrderEntity;
import com.example.order.domain.OrderItemEntity;
import com.example.order.domain.OrderStatus;
import com.example.order.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SellerOrderServiceTest {

    private static final UUID SELLER_A = UUID.randomUUID();
    private static final UUID SELLER_B = UUID.randomUUID();
    private static final UUID OTHER_SELLER = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final SellerOrderService service = new SellerOrderService(orderRepository);

    @Test
    void listsOrdersWithOnlySellerItemsAndSellerTotals() {
        UUID orderId = UUID.randomUUID();
        OrderEntity order = order(orderId, OrderStatus.PENDING, "USD", new BigDecimal("87.50"));
        order.addItem(item(orderId, 1, SELLER_A, "Coffee", 2, "21.25"));
        order.addItem(item(orderId, 2, SELLER_B, "Mug", 3, "12.00"));
        order.addItem(item(orderId, 3, SELLER_A, "Tea", 1, "8.50"));
        PageRequest pageRequest = PageRequest.of(1, 10);
        when(orderRepository.searchBySeller(SELLER_A, OrderStatus.PENDING, pageRequest))
                .thenReturn(new PageImpl<>(List.of(order), pageRequest, 11));

        SellerOrderPageResult result = service.listOrders(
                SELLER_A,
                OrderStatus.PENDING,
                1,
                10
        );

        assertEquals(1, result.items().size());
        SellerOrderSummaryResult summary = result.items().getFirst();
        assertEquals(orderId, summary.orderId());
        assertEquals("PENDING", summary.status());
        assertEquals("USD", summary.currency());
        assertEquals(order.getCreatedAt(), summary.createdAt());
        assertEquals(2, summary.itemCount());
        assertEquals(3, summary.totalQuantity());
        assertEquals(new BigDecimal("51.00"), summary.sellerTotalAmount());
        assertEquals(1, result.page());
        assertEquals(10, result.size());
        assertEquals(11, result.totalElements());
        assertEquals(2, result.totalPages());
    }

    @Test
    void returnsSellerDetailWithOnlyOwnItemsSortedByLineNumber() {
        UUID orderId = UUID.randomUUID();
        OrderEntity order = order(orderId, OrderStatus.CONFIRMED, "USD", new BigDecimal("87.50"));
        order.addItem(item(orderId, 3, SELLER_A, "Tea", 1, "8.50"));
        order.addItem(item(orderId, 2, SELLER_B, "Mug", 3, "12.00"));
        order.addItem(item(orderId, 1, SELLER_A, "Coffee", 2, "21.25"));
        order.addItem(new OrderItemEntity(
                orderId, 4, null, UUID.randomUUID(), "Legacy item", 5, new BigDecimal("1.00")));
        when(orderRepository.findWithItemsById(orderId)).thenReturn(Optional.of(order));

        SellerOrderDetailResult result = service.getOrder(SELLER_A, orderId);

        assertEquals(orderId, result.orderId());
        assertEquals("CONFIRMED", result.status());
        assertEquals("USD", result.currency());
        assertEquals(order.getCreatedAt(), result.createdAt());
        assertEquals(2, result.itemCount());
        assertEquals(3, result.totalQuantity());
        assertEquals(new BigDecimal("51.00"), result.sellerTotalAmount());
        assertEquals(2, result.items().size());
        assertEquals(1, result.items().get(0).lineNumber());
        assertEquals("Coffee", result.items().get(0).productName());
        assertEquals(new BigDecimal("42.50"), result.items().get(0).lineTotal());
        assertEquals(3, result.items().get(1).lineNumber());
        assertEquals("Tea", result.items().get(1).productName());
        assertEquals(new BigDecimal("8.50"), result.items().get(1).lineTotal());

        SellerOrderDetailResult otherSeller = service.getOrder(SELLER_B, orderId);
        assertEquals(1, otherSeller.itemCount());
        assertEquals(3, otherSeller.totalQuantity());
        assertEquals(new BigDecimal("36.00"), otherSeller.sellerTotalAmount());
        assertEquals("Mug", otherSeller.items().getFirst().productName());
    }

    @Test
    void treatsMissingLegacyOrForeignOrderAsNotFoundForSellerDetail() {
        UUID orderId = UUID.randomUUID();
        OrderEntity legacy = order(orderId, OrderStatus.PENDING, "USD", new BigDecimal("5.00"));
        legacy.addItem(new OrderItemEntity(
                orderId, 1, null, UUID.randomUUID(), "Legacy item", 1, new BigDecimal("5.00")));
        when(orderRepository.findWithItemsById(orderId)).thenReturn(Optional.of(legacy));

        assertThrows(OrderNotFoundException.class, () -> service.getOrder(OTHER_SELLER, orderId));

        UUID missingId = UUID.randomUUID();
        when(orderRepository.findWithItemsById(missingId)).thenReturn(Optional.empty());
        assertThrows(OrderNotFoundException.class, () -> service.getOrder(OTHER_SELLER, missingId));
    }

    @Test
    void aggregatesSellerRevenueByCurrencyAndStatus() {
        when(orderRepository.aggregateSellerRevenue(SELLER_A)).thenReturn(rows(
                new Object[]{"USD", "CONFIRMED", new BigDecimal("42.50"), 1L},
                new Object[]{"USD", "PENDING", new BigDecimal("21.25"), 2L},
                new Object[]{"USD", "CANCELLED", new BigDecimal("15.00"), 3L},
                new Object[]{"EUR", "CONFIRMED", new BigDecimal("10.00"), 1L},
                new Object[]{"EUR", "PENDING", null, 1L},
                new Object[]{"EUR", "CANCELLED", new BigDecimal("7.00"), 1L}
        ));

        SellerRevenueResult result = service.getRevenue(SELLER_A);

        assertEquals(2, result.items().size());
        SellerRevenueCurrencyResult eur = result.items().get(0);
        assertEquals("EUR", eur.currency());
        assertEquals(new BigDecimal("10.00"), eur.confirmedRevenue());
        assertEquals(1, eur.confirmedOrders());
        assertEquals(new BigDecimal("0.00"), eur.pendingAmount());
        assertEquals(1, eur.pendingOrders());
        assertEquals(1, eur.cancelledOrders());

        SellerRevenueCurrencyResult usd = result.items().get(1);
        assertEquals("USD", usd.currency());
        assertEquals(new BigDecimal("42.50"), usd.confirmedRevenue());
        assertEquals(1, usd.confirmedOrders());
        assertEquals(new BigDecimal("21.25"), usd.pendingAmount());
        assertEquals(2, usd.pendingOrders());
        assertEquals(3, usd.cancelledOrders());
    }

    @Test
    void returnsEmptyRevenueWhenSellerHasNoSales() {
        when(orderRepository.aggregateSellerRevenue(SELLER_B)).thenReturn(List.of());

        SellerRevenueResult result = service.getRevenue(SELLER_B);

        assertEquals(0, result.items().size());
        verify(orderRepository).aggregateSellerRevenue(eq(SELLER_B));
    }

    private OrderEntity order(UUID orderId, OrderStatus status, String currency, BigDecimal total) {
        return new OrderEntity(
                orderId,
                CUSTOMER_ID,
                UUID.randomUUID(),
                status,
                currency,
                total,
                Instant.parse("2026-12-01T10:00:00Z"),
                "key",
                "hash",
                OrderRequestHasher.VERSION
        );
    }

    private OrderItemEntity item(
            UUID orderId,
            int lineNumber,
            UUID sellerId,
            String name,
            int quantity,
            String price
    ) {
        return new OrderItemEntity(
                orderId,
                lineNumber,
                sellerId,
                UUID.randomUUID(),
                name,
                quantity,
                new BigDecimal(price)
        );
    }

    private List<Object[]> rows(Object[]... rows) {
        return List.of(rows);
    }
}
