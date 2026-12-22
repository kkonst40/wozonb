package com.example.order.application;

import com.example.order.catalog.CatalogProduct;
import com.example.order.catalog.ProductCatalog;
import com.example.order.catalog.ProductCatalogUnavailableException;
import com.example.order.domain.OrderEntity;
import com.example.order.domain.OrderItemEntity;
import com.example.order.domain.OrderStatus;
import com.example.order.inventory.InsufficientStockException;
import com.example.order.inventory.InventoryItem;
import com.example.order.inventory.InventoryProductUnavailableException;
import com.example.order.inventory.InventoryReservationClient;
import com.example.order.inventory.InventoryReservationConflictException;
import com.example.order.inventory.InventoryShortage;
import com.example.order.inventory.InventoryUnavailableException;
import com.example.order.repository.OrderRepository;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderServiceTest {

    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID PAYMENT_METHOD_ID = UUID.randomUUID();
    private static final UUID PRODUCT_ID = UUID.randomUUID();
    private static final UUID SECOND_PRODUCT_ID = UUID.randomUUID();
    private static final UUID SELLER_ID = UUID.randomUUID();
    private static final BigDecimal PRICE = new BigDecimal("21.25");

    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final OrderCreationTxService orderCreationTxService = mock(OrderCreationTxService.class);
    private final OrderRequestHasher requestHasher = mock(OrderRequestHasher.class);
    private final ProductCatalog productCatalog = mock(ProductCatalog.class);
    private final InventoryReservationClient inventoryReservationClient =
            mock(InventoryReservationClient.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final OrderService orderService = new OrderService(
            orderRepository,
            orderCreationTxService,
            requestHasher,
            productCatalog,
            inventoryReservationClient,
            meterRegistry
    );

    @BeforeEach
    void defaultStubs() {
        when(orderRepository.findByCustomerIdAndIdempotencyKey(any(), any())).thenReturn(Optional.empty());
        when(requestHasher.hash(any())).thenReturn("hash");
        when(productCatalog.findByIds(any()))
                .thenReturn(List.of(product("Coffee", PRICE, "USD", true)));
        doNothing().when(inventoryReservationClient).reserve(any(), any());
        doNothing().when(inventoryReservationClient).release(any());
    }

    @Test
    void rejectsNullIdempotencyKey() {
        assertThrows(
                InvalidIdempotencyKeyException.class,
                () -> orderService.createOrder(command(1), null)
        );
    }

    @Test
    void rejectsBlankIdempotencyKey() {
        assertThrows(
                InvalidIdempotencyKeyException.class,
                () -> orderService.createOrder(command(1), "   ")
        );
    }

    @Test
    void rejectsOversizedIdempotencyKey() {
        assertThrows(
                InvalidIdempotencyKeyException.class,
                () -> orderService.createOrder(command(1), "x".repeat(256))
        );
    }

    @Test
    void acceptsIdempotencyKeyOfExactlyMaximumLength() {
        OrderEntity created = orderWithItem(OrderStatus.PENDING);
        when(orderCreationTxService.create(any(), any(), any(), any(), any())).thenReturn(created);

        OrderCreationResult result = orderService.createOrder(command(1), "x".repeat(255));

        assertFalse(result.replayed());
        assertEquals(created.getId(), result.order().id());
    }

    @Test
    void replaysExistingOrderWhenRequestMatches() {
        OrderEntity existing = orderWithItem(OrderStatus.PENDING);
        when(orderRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, "key"))
                .thenReturn(Optional.of(existing));
        when(requestHasher.matches(existing, command(1), "hash")).thenReturn(true);

        OrderCreationResult result = orderService.createOrder(command(1), "key");

        assertTrue(result.replayed());
        assertEquals(existing.getId(), result.order().id());
        verify(orderCreationTxService, never()).create(any(), any(), any(), any(), any());
        assertEquals(1.0, counter("orders.idempotency.replayed"));
    }

    @Test
    void rejectsReplayWhenRequestDiffers() {
        OrderEntity existing = orderWithItem(OrderStatus.PENDING);
        when(orderRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, "key"))
                .thenReturn(Optional.of(existing));
        when(requestHasher.matches(existing, command(2), "hash")).thenReturn(false);

        assertThrows(IdempotencyConflictException.class, () -> orderService.createOrder(command(2), "key"));
        verify(orderCreationTxService, never()).create(any(), any(), any(), any(), any());
        assertEquals(1.0, counter("orders.idempotency.conflicts"));
    }

    @Test
    void recoversFromIdempotencyRaceWhenOrderAppearsAfterConflict() {
        OrderEntity existing = orderWithItem(OrderStatus.PENDING);
        when(orderRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, "key"))
                .thenReturn(Optional.empty(), Optional.of(existing));
        when(orderCreationTxService.create(any(), any(), any(), any(), any()))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));
        when(requestHasher.matches(existing, command(1), "hash")).thenReturn(true);

        OrderCreationResult result = orderService.createOrder(command(1), "key");

        assertTrue(result.replayed());
        assertEquals(1.0, counter("orders.idempotency.race_recovered"));
    }

    @Test
    void propagatesDataIntegrityViolationWhenNoOrderAppears() {
        when(orderCreationTxService.create(any(), any(), any(), any(), any()))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThrows(
                DataIntegrityViolationException.class,
                () -> orderService.createOrder(command(1), "key")
        );
        verify(inventoryReservationClient).release(any());
    }

    @Test
    void rejectsUnknownProduct() {
        when(productCatalog.findByIds(any())).thenReturn(List.of());

        assertThrows(InvalidOrderException.class, () -> orderService.createOrder(command(1), "key"));
        verify(orderCreationTxService, never()).create(any(), any(), any(), any(), any());
    }

    @Test
    void rejectsInactiveProduct() {
        when(productCatalog.findByIds(any()))
                .thenReturn(List.of(product("Coffee", PRICE, "USD", false)));

        assertThrows(InvalidOrderException.class, () -> orderService.createOrder(command(1), "key"));
    }

    @Test
    void rejectsProductCurrencyMismatch() {
        when(productCatalog.findByIds(any()))
                .thenReturn(List.of(product("Coffee", PRICE, "EUR", true)));

        assertThrows(InvalidOrderException.class, () -> orderService.createOrder(command(1), "key"));
    }

    @Test
    void rejectsInvalidCatalogData() {
        List<CatalogProduct> invalidProducts = List.of(
                new CatalogProduct(PRODUCT_ID, null, PRICE, "USD", true, SELLER_ID),
                new CatalogProduct(PRODUCT_ID, "   ", PRICE, "USD", true, SELLER_ID),
                new CatalogProduct(PRODUCT_ID, "Coffee", null, "USD", true, SELLER_ID),
                new CatalogProduct(PRODUCT_ID, "Coffee", BigDecimal.ZERO, "USD", true, SELLER_ID),
                new CatalogProduct(PRODUCT_ID, "Coffee", new BigDecimal("-1.00"), "USD", true, SELLER_ID),
                new CatalogProduct(PRODUCT_ID, "Coffee", new BigDecimal("1.234"), "USD", true, SELLER_ID),
                new CatalogProduct(PRODUCT_ID, "Coffee", PRICE, "USD", true, null)
        );

        for (CatalogProduct invalidProduct : invalidProducts) {
            when(productCatalog.findByIds(any())).thenReturn(List.of(invalidProduct));
            assertThrows(
                    IllegalStateException.class,
                    () -> orderService.createOrder(command(1), "key"),
                    "Expected invalid catalog product to be rejected: " + invalidProduct
            );
        }
    }

    @Test
    void propagatesCatalogUnavailableException() {
        when(productCatalog.findByIds(any()))
                .thenThrow(new ProductCatalogUnavailableException("catalog is down"));

        assertThrows(
                ProductCatalogUnavailableException.class,
                () -> orderService.createOrder(command(1), "key")
        );
        verify(orderCreationTxService, never()).create(any(), any(), any(), any(), any());
    }

    @Test
    void recordsCreationTimerEvenWhenItemResolutionFails() {
        when(productCatalog.findByIds(any())).thenReturn(List.of());

        assertThrows(InvalidOrderException.class, () -> orderService.createOrder(command(1), "key"));

        Timer timer = meterRegistry.find("orders.creation.duration")
                .tag("currency", "USD")
                .timer();
        assertNotNull(timer);
        assertEquals(1, timer.count());
    }

    @Test
    void resolvesItemsInRequestOrderAndPassesThemToTransaction() {
        OrderEntity created = orderWithItem(OrderStatus.PENDING);
        when(orderCreationTxService.create(any(), any(), any(), any(), any())).thenReturn(created);

        orderService.createOrder(command(2), "key");

        verify(orderCreationTxService).create(
                any(),
                any(),
                eq(List.of(new ResolvedOrderItem(PRODUCT_ID, "Coffee", 2, PRICE, SELLER_ID))),
                eq("key"),
                eq("hash")
        );
    }

    @Test
    void reservesInventoryBeforeCreatingOrderAndPassesTheSameOrderId() {
        OrderEntity created = orderWithItem(OrderStatus.PENDING);
        when(orderCreationTxService.create(any(), any(), any(), any(), any())).thenReturn(created);

        orderService.createOrder(command(1), "key");

        ArgumentCaptor<UUID> orderIdCaptor = ArgumentCaptor.forClass(UUID.class);
        verify(inventoryReservationClient).reserve(
                orderIdCaptor.capture(),
                eq(List.of(new InventoryItem(PRODUCT_ID, 1)))
        );
        verify(orderCreationTxService).create(
                eq(orderIdCaptor.getValue()),
                any(),
                any(),
                eq("key"),
                eq("hash")
        );
    }

    @Test
    void releasesReservationWhenOrderCreationFails() {
        when(orderCreationTxService.create(any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("database failure"));

        assertThrows(
                IllegalStateException.class,
                () -> orderService.createOrder(command(1), "key")
        );

        verify(inventoryReservationClient).release(any());
    }

    @Test
    void doesNotReleaseReservationWhenCommittedOrderExistsAfterAmbiguousFailure() {
        AtomicReference<OrderEntity> committed = new AtomicReference<>();
        when(orderRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, "key"))
                .thenReturn(Optional.empty())
                .thenAnswer(invocation -> Optional.ofNullable(committed.get()));
        when(orderCreationTxService.create(any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    UUID generatedOrderId = invocation.getArgument(0);
                    committed.set(orderWithItem(generatedOrderId, OrderStatus.PENDING));
                    throw new IllegalStateException("ambiguous commit");
                });
        when(requestHasher.matches(any(), eq(command(1)), eq("hash"))).thenReturn(true);

        OrderCreationResult result = orderService.createOrder(command(1), "key");

        assertTrue(result.replayed());
        assertEquals(committed.get().getId(), result.order().id());
        verify(inventoryReservationClient, never()).release(any());
    }

    @Test
    void releasesReservationWhenDifferentOrderExistsAfterAmbiguousFailure() {
        OrderEntity existing = orderWithItem(OrderStatus.PENDING);
        when(orderRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, "key"))
                .thenReturn(Optional.empty(), Optional.of(existing));
        when(orderCreationTxService.create(any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("ambiguous failure"));
        when(requestHasher.matches(existing, command(1), "hash")).thenReturn(true);

        OrderCreationResult result = orderService.createOrder(command(1), "key");

        assertTrue(result.replayed());
        assertEquals(existing.getId(), result.order().id());
        verify(inventoryReservationClient).release(any());
        assertEquals(1.0, counter("orders.idempotency.race_recovered"));
    }

    @Test
    void propagatesInsufficientStockWithoutCreatingOrderOrReleasing() {
        doThrow(new InsufficientStockException(List.of(
                new InventoryShortage(PRODUCT_ID, 5, 1)
        ))).when(inventoryReservationClient).reserve(any(), any());

        assertThrows(
                InsufficientStockException.class,
                () -> orderService.createOrder(command(5), "key")
        );

        verify(orderCreationTxService, never()).create(any(), any(), any(), any(), any());
        verify(inventoryReservationClient, never()).release(any());
    }

    @Test
    void releasesReservationWhenInventoryServiceFailsAmbiguously() {
        doThrow(new InventoryUnavailableException("inventory is down"))
                .when(inventoryReservationClient).reserve(any(), any());

        assertThrows(
                InventoryUnavailableException.class,
                () -> orderService.createOrder(command(1), "key")
        );

        verify(inventoryReservationClient).release(any());
        verify(orderCreationTxService, never()).create(any(), any(), any(), any(), any());
    }

    @Test
    void mapsUnavailableProductToInvalidOrder() {
        doThrow(new InventoryProductUnavailableException("Product is not active"))
                .when(inventoryReservationClient).reserve(any(), any());

        assertThrows(
                InvalidOrderException.class,
                () -> orderService.createOrder(command(1), "key")
        );

        verify(inventoryReservationClient, never()).release(any());
        verify(orderCreationTxService, never()).create(any(), any(), any(), any(), any());
    }

    @Test
    void doesNotReserveInventoryForIdempotentReplay() {
        OrderEntity existing = orderWithItem(OrderStatus.PENDING);
        when(orderRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, "key"))
                .thenReturn(Optional.of(existing));
        when(requestHasher.matches(existing, command(1), "hash")).thenReturn(true);

        orderService.createOrder(command(1), "key");

        verify(inventoryReservationClient, never()).reserve(any(), any());
    }

    @Test
    void aggregatesDuplicateProductQuantitiesForReservation() {
        OrderEntity created = orderWithItem(OrderStatus.PENDING);
        when(orderCreationTxService.create(any(), any(), any(), any(), any())).thenReturn(created);

        orderService.createOrder(new CreateOrderCommand(
                CUSTOMER_ID,
                PAYMENT_METHOD_ID,
                "USD",
                List.of(
                        new CreateOrderItemCommand(PRODUCT_ID, 2),
                        new CreateOrderItemCommand(PRODUCT_ID, 3)
                )
        ), "key");

        verify(inventoryReservationClient).reserve(
                any(),
                eq(List.of(new InventoryItem(PRODUCT_ID, 5)))
        );
    }

    @Test
    void rejectsReservationQuantityAboveLimit() {
        assertThrows(
                InvalidOrderException.class,
                () -> orderService.createOrder(command(1_000_000_001), "key")
        );

        verify(inventoryReservationClient, never()).reserve(any(), any());
        verify(orderCreationTxService, never()).create(any(), any(), any(), any(), any());
    }

    @Test
    void propagatesInventoryReservationConflictWithoutReleasingOrCreatingOrder() {
        doThrow(new InventoryReservationConflictException("reservation expired"))
                .when(inventoryReservationClient).reserve(any(), any());

        assertThrows(
                InventoryReservationConflictException.class,
                () -> orderService.createOrder(command(1), "key")
        );

        verify(inventoryReservationClient, never()).release(any());
        verify(orderCreationTxService, never()).create(any(), any(), any(), any(), any());
    }

    @Test
    void leavesReservationForTtlCleanupWhenAmbiguousFailureLookupFails() {
        when(orderRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, "key"))
                .thenReturn(Optional.empty())
                .thenThrow(new RuntimeException("lookup failed"));
        when(orderCreationTxService.create(any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("ambiguous commit"));

        assertThrows(
                IllegalStateException.class,
                () -> orderService.createOrder(command(1), "key")
        );

        verify(inventoryReservationClient, never()).release(any());
    }

    @Test
    void releasesReservationWhenReplayAfterAmbiguousFailureConflicts() {
        OrderEntity existing = orderWithItem(OrderStatus.PENDING);
        when(orderRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, "key"))
                .thenReturn(Optional.empty(), Optional.of(existing));
        when(orderCreationTxService.create(any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("ambiguous commit"));
        when(requestHasher.matches(existing, command(1), "hash")).thenReturn(false);

        assertThrows(
                IdempotencyConflictException.class,
                () -> orderService.createOrder(command(1), "key")
        );

        verify(inventoryReservationClient).release(any());
        assertEquals(1.0, counter("orders.idempotency.conflicts"));
    }

    @Test
    void swallowsReleaseFailureAndCountsMetricAfterOrderCreationFailure() {
        when(orderCreationTxService.create(any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("database failure"));
        doThrow(new RuntimeException("release failed"))
                .when(inventoryReservationClient).release(any());

        assertThrows(
                IllegalStateException.class,
                () -> orderService.createOrder(command(1), "key")
        );

        assertEquals(1.0, counter("orders.inventory.release_failures"));
    }

    @Test
    void listOrdersMapsSummariesAndPagination() {
        OrderEntity order = orderWithItem(OrderStatus.CONFIRMED);
        PageRequest pageRequest = PageRequest.of(1, 2);
        when(orderRepository.search(CUSTOMER_ID, OrderStatus.CONFIRMED, pageRequest))
                .thenReturn(new PageImpl<>(List.of(order), pageRequest, 5));

        OrderPageResult result = orderService.listOrders(
                CUSTOMER_ID,
                OrderStatus.CONFIRMED,
                1,
                2
        );

        assertEquals(1, result.items().size());
        OrderSummaryResult summary = result.items().getFirst();
        assertEquals(order.getId(), summary.id());
        assertEquals(CUSTOMER_ID, summary.customerId());
        assertEquals(PAYMENT_METHOD_ID, summary.paymentMethodId());
        assertEquals("CONFIRMED", summary.status());
        assertEquals("USD", summary.currency());
        assertEquals(PRICE, summary.totalAmount());
        assertEquals(order.getCreatedAt(), summary.createdAt());
        assertEquals(1, result.page());
        assertEquals(2, result.size());
        assertEquals(5, result.totalElements());
        assertEquals(3, result.totalPages());
    }

    @Test
    void getOrderMapsItemsSortedByLineNumber() {
        UUID orderId = UUID.randomUUID();
        OrderEntity order = new OrderEntity(
                orderId,
                CUSTOMER_ID,
                PAYMENT_METHOD_ID,
                OrderStatus.PENDING,
                "USD",
                new BigDecimal("29.75"),
                Instant.now(),
                "key",
                "hash",
                OrderRequestHasher.VERSION
        );
        order.addItem(new OrderItemEntity(orderId, 2, SELLER_ID, SECOND_PRODUCT_ID, "Tea", 1, new BigDecimal("8.50")));
        order.addItem(new OrderItemEntity(orderId, 1, SELLER_ID, PRODUCT_ID, "Coffee", 1, PRICE));
        when(orderRepository.findWithItemsById(orderId)).thenReturn(Optional.of(order));

        OrderResult result = orderService.getOrder(orderId);

        assertEquals(orderId, result.id());
        assertEquals(2, result.items().size());
        assertEquals(1, result.items().getFirst().lineNumber());
        assertEquals("Coffee", result.items().getFirst().productName());
        assertEquals(2, result.items().get(1).lineNumber());
        assertEquals("Tea", result.items().get(1).productName());
    }

    @Test
    void getOrderThrowsWhenOrderIsMissing() {
        UUID orderId = UUID.randomUUID();
        when(orderRepository.findWithItemsById(orderId)).thenReturn(Optional.empty());

        assertThrows(OrderNotFoundException.class, () -> orderService.getOrder(orderId));
    }

    private CreateOrderCommand command(int quantity) {
        return new CreateOrderCommand(
                CUSTOMER_ID,
                PAYMENT_METHOD_ID,
                "USD",
                List.of(new CreateOrderItemCommand(PRODUCT_ID, quantity))
        );
    }

    private CatalogProduct product(String name, BigDecimal price, String currency, boolean active) {
        return new CatalogProduct(PRODUCT_ID, name, price, currency, active, SELLER_ID);
    }

    private OrderEntity orderWithItem(OrderStatus status) {
        return orderWithItem(UUID.randomUUID(), status);
    }

    private OrderEntity orderWithItem(UUID orderId, OrderStatus status) {
        OrderEntity order = new OrderEntity(
                orderId,
                CUSTOMER_ID,
                PAYMENT_METHOD_ID,
                status,
                "USD",
                PRICE,
                Instant.now(),
                "key",
                "hash",
                OrderRequestHasher.VERSION
        );
        order.addItem(new OrderItemEntity(orderId, 1, SELLER_ID, PRODUCT_ID, "Coffee", 1, PRICE));
        return order;
    }

    private double counter(String name) {
        var counter = meterRegistry.find(name).counter();
        return counter == null ? 0.0 : counter.count();
    }
}
