package com.example.order.application;

import com.example.order.TestcontainersConfiguration;
import com.example.order.catalog.StubProductCatalog;
import com.example.order.messaging.contract.OrderCreatedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class OrderServiceIntegrationTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void createsOrderAndOutboxEventInSameTransaction() {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        CreateOrderCommand command = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(
                        new CreateOrderItemCommand(StubProductCatalog.COFFEE_ID, 2),
                        new CreateOrderItemCommand(StubProductCatalog.TEA_ID, 1)
                )
        );

        OrderResult result = orderService.createOrder(command, UUID.randomUUID().toString()).order();

        assertEquals(new java.math.BigDecimal("51.00"), result.totalAmount());
        assertEquals(
                2,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM order_items WHERE order_id = ?",
                        Integer.class,
                        result.id()
                )
        );
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = 'OrderCreated'",
                        Integer.class,
                        result.id()
                )
        );

        String payload = jdbcTemplate.queryForObject(
                "SELECT payload::text FROM outbox_events WHERE aggregate_id = ?",
                String.class,
                result.id()
        );
        OrderCreatedEvent event = jsonMapper.readValue(payload, OrderCreatedEvent.class);
        assertEquals("OrderCreated", event.eventType());
        assertEquals("Order", event.aggregateType());
        assertEquals(result.id(), event.aggregateId());
        assertEquals(result.id(), event.payload().id());
        assertEquals(customerId, event.payload().customerId());
        assertEquals(paymentMethodId, event.payload().paymentMethodId());
        assertEquals(0, new java.math.BigDecimal("51.00").compareTo(event.payload().totalAmount()));
        assertEquals(2, event.payload().items().size());
        assertEquals(2, event.payload().items().getFirst().quantity());
        assertEquals("Tea", event.payload().items().get(1).productName());
    }

    @Test
    void findsOrderWithItems() {
        CreateOrderCommand command = new CreateOrderCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "USD",
                List.of(
                        new CreateOrderItemCommand(StubProductCatalog.COFFEE_ID, 2),
                        new CreateOrderItemCommand(StubProductCatalog.TEA_ID, 1)
                )
        );

        OrderResult created = orderService.createOrder(command, UUID.randomUUID().toString()).order();
        OrderResult found = orderService.getOrder(created.id());

        assertEquals(created.id(), found.id());
        assertEquals(command.customerId(), found.customerId());
        assertEquals("PENDING", found.status());
        assertEquals(0, new java.math.BigDecimal("51.00").compareTo(found.totalAmount()));
        assertEquals(2, found.items().size());
        assertEquals(1, found.items().getFirst().lineNumber());
        assertEquals("Coffee", found.items().getFirst().productName());
        assertEquals(2, found.items().getFirst().quantity());
        assertEquals(2, found.items().get(1).lineNumber());
        assertEquals("Tea", found.items().get(1).productName());

        assertThrows(OrderNotFoundException.class, () -> orderService.getOrder(UUID.randomUUID()));
    }

}
