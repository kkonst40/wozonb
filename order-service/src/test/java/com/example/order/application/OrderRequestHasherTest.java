package com.example.order.application;

import com.example.order.domain.OrderEntity;
import com.example.order.domain.OrderItemEntity;
import com.example.order.domain.OrderStatus;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderRequestHasherTest {

    private final OrderRequestHasher hasher = new OrderRequestHasher(JsonMapper.builder().build());

    @Test
    void equivalentRequestsHaveTheSameHash() {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();

        CreateOrderCommand first = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(new CreateOrderItemCommand(productId, 2))
        );
        CreateOrderCommand second = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(new CreateOrderItemCommand(productId, 2))
        );

        assertEquals(hasher.hash(first), hasher.hash(second));
    }

    @Test
    void itemOrderChangesHash() {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID coffeeId = UUID.randomUUID();
        UUID teaId = UUID.randomUUID();

        CreateOrderCommand first = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(
                        new CreateOrderItemCommand(coffeeId, 1),
                        new CreateOrderItemCommand(teaId, 1)
                )
        );
        CreateOrderCommand second = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(
                        new CreateOrderItemCommand(teaId, 1),
                        new CreateOrderItemCommand(coffeeId, 1)
                )
        );

        assertNotEquals(hasher.hash(first), hasher.hash(second));
    }

    @Test
    void productOrQuantityChangesHash() {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID anotherProductId = UUID.randomUUID();

        CreateOrderCommand base = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(new CreateOrderItemCommand(productId, 1))
        );
        CreateOrderCommand changedQuantity = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(new CreateOrderItemCommand(productId, 2))
        );
        CreateOrderCommand changedProduct = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(new CreateOrderItemCommand(anotherProductId, 1))
        );

        assertNotEquals(hasher.hash(base), hasher.hash(changedQuantity));
        assertNotEquals(hasher.hash(base), hasher.hash(changedProduct));
    }

    @Test
    void currencyIsNormalizedToUpperCase() {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();

        CreateOrderCommand upper = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(new CreateOrderItemCommand(productId, 1))
        );
        CreateOrderCommand lower = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "usd",
                List.of(new CreateOrderItemCommand(productId, 1))
        );

        assertEquals(hasher.hash(upper), hasher.hash(lower));
    }

    @Test
    void customerPaymentMethodAndCurrencyChangeTheHash() {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        CreateOrderCommand base = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(new CreateOrderItemCommand(productId, 1))
        );

        assertNotEquals(hasher.hash(base), hasher.hash(new CreateOrderCommand(
                UUID.randomUUID(), paymentMethodId, "USD",
                List.of(new CreateOrderItemCommand(productId, 1)))));
        assertNotEquals(hasher.hash(base), hasher.hash(new CreateOrderCommand(
                customerId, UUID.randomUUID(), "USD",
                List.of(new CreateOrderItemCommand(productId, 1)))));
        assertNotEquals(hasher.hash(base), hasher.hash(new CreateOrderCommand(
                customerId, paymentMethodId, "EUR",
                List.of(new CreateOrderItemCommand(productId, 1)))));
    }

    @Test
    void hashIsDerivedFromStableCanonicalJson() throws Exception {
        UUID customerId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID paymentMethodId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID productId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        CreateOrderCommand command = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(new CreateOrderItemCommand(productId, 2))
        );
        String canonical = """
                {"version":2,"customerId":"11111111-1111-1111-1111-111111111111",\
                "paymentMethodId":"22222222-2222-2222-2222-222222222222","currency":"USD",\
                "items":[{"productId":"33333333-3333-3333-3333-333333333333","quantity":2}]}\
                """;
        String expected = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8))
        );

        String actual = hasher.hash(command);

        assertEquals(expected, actual);
        assertEquals(64, actual.length());
        assertEquals(actual.toLowerCase(), actual);
    }

    @Test
    void matchesUsesStoredHashForCurrentVersion() {
        CreateOrderCommand command = command();
        OrderEntity order = new OrderEntity(
                UUID.randomUUID(),
                command.customerId(),
                command.paymentMethodId(),
                OrderStatus.PENDING,
                "USD",
                new BigDecimal("21.25"),
                Instant.now(),
                "key",
                hasher.hash(command),
                OrderRequestHasher.VERSION
        );

        assertTrue(hasher.matches(order, command, hasher.hash(command)));
        assertFalse(hasher.matches(order, command, "different"));
    }

    @Test
    void matchesFallsBackToRequestIdentityForLegacyOrders() {
        CreateOrderCommand command = command();
        OrderEntity order = legacyOrder(command, null);

        assertTrue(hasher.matches(order, command, "legacy-hash"));
    }

    @Test
    void legacyMatchRejectsDifferentCustomerPaymentMethodCurrencyOrItemCount() {
        CreateOrderCommand command = command();
        OrderEntity base = legacyOrder(command, null);

        OrderEntity differentCustomer = legacyOrder(command, UUID.randomUUID());
        assertFalse(hasher.matches(differentCustomer, command, "legacy-hash"));

        CreateOrderCommand differentPayment = new CreateOrderCommand(
                command.customerId(), UUID.randomUUID(), command.currency(), command.items());
        assertFalse(hasher.matches(base, differentPayment, "legacy-hash"));

        CreateOrderCommand differentCurrency = new CreateOrderCommand(
                command.customerId(), command.paymentMethodId(), "EUR", command.items());
        assertFalse(hasher.matches(base, differentCurrency, "legacy-hash"));

        CreateOrderCommand differentItemCount = new CreateOrderCommand(
                command.customerId(), command.paymentMethodId(), command.currency(),
                List.of(new CreateOrderItemCommand(command.items().getFirst().productId(), 1),
                        new CreateOrderItemCommand(UUID.randomUUID(), 1)));
        assertFalse(hasher.matches(base, differentItemCount, "legacy-hash"));
    }

    @Test
    void legacyMatchComparesProductAndQuantityByLineNumberRegardlessOfPersistedOrder() {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID firstProduct = UUID.randomUUID();
        UUID secondProduct = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        CreateOrderCommand command = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(
                        new CreateOrderItemCommand(firstProduct, 1),
                        new CreateOrderItemCommand(secondProduct, 3)
                )
        );
        OrderEntity order = new OrderEntity(
                orderId, customerId, paymentMethodId, OrderStatus.PENDING, "USD",
                new BigDecimal("10.00"), Instant.now(), "key", null, 1);
        order.addItem(new OrderItemEntity(orderId, 2, secondProduct, "Tea", 3, new BigDecimal("5.00")));
        order.addItem(new OrderItemEntity(orderId, 1, firstProduct, "Coffee", 1, new BigDecimal("5.00")));

        assertTrue(hasher.matches(order, command, "legacy-hash"));

        CreateOrderCommand wrongQuantity = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(
                        new CreateOrderItemCommand(firstProduct, 1),
                        new CreateOrderItemCommand(secondProduct, 2)
                )
        );
        assertFalse(hasher.matches(order, wrongQuantity, "legacy-hash"));
    }

    @Test
    void legacyCurrencyComparisonIsCaseInsensitive() {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        CreateOrderCommand command = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "usd",
                List.of(new CreateOrderItemCommand(productId, 1))
        );
        OrderEntity order = new OrderEntity(
                orderId, customerId, paymentMethodId, OrderStatus.PENDING, "USD",
                new BigDecimal("1.00"), Instant.now(), "key", null, 1);
        order.addItem(new OrderItemEntity(orderId, 1, productId, "Coffee", 1, new BigDecimal("1.00")));

        assertTrue(hasher.matches(order, command, "legacy-hash"));
    }

    private CreateOrderCommand command() {
        return new CreateOrderCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "USD",
                List.of(new CreateOrderItemCommand(UUID.randomUUID(), 1))
        );
    }

    private OrderEntity legacyOrder(CreateOrderCommand command, UUID customerOverride) {
        UUID orderId = UUID.randomUUID();
        OrderEntity order = new OrderEntity(
                orderId,
                customerOverride == null ? command.customerId() : customerOverride,
                command.paymentMethodId(),
                OrderStatus.PENDING,
                "USD",
                new BigDecimal("1.00"),
                Instant.now(),
                "key",
                null,
                1
        );
        for (int index = 0; index < command.items().size(); index++) {
            CreateOrderItemCommand item = command.items().get(index);
            order.addItem(new OrderItemEntity(
                    orderId,
                    index + 1,
                    item.productId(),
                    "Product",
                    item.quantity(),
                    new BigDecimal("1.00")
            ));
        }
        return order;
    }
}
