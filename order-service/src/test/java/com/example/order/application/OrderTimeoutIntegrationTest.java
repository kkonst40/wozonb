package com.example.order.application;

import com.example.order.TestcontainersConfiguration;
import com.example.order.catalog.StubProductCatalog;
import com.example.order.messaging.contract.PaymentResultEvent;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
        "app.order.pending-alert-enabled=true",
        "app.order.pending-alert-after=15m",
        "app.order.pending-alert-poll-interval=1h",
        "app.outbox.poll-interval=1h"
})
class OrderTimeoutIntegrationTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private PaymentResultHandler paymentResultHandler;

    @Autowired
    private OrderTimeoutScheduler orderTimeoutScheduler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void alertsOldPendingOrderWithoutCancellingItOrRemovingItsOutboxEvent() {
        OrderResult order = createOrder();
        makeOld(order.id());
        double alertsBefore = meterRegistry.get("orders.pending.stale.detected").counter().count();

        orderTimeoutScheduler.alertStalePendingOrders();

        assertEquals("PENDING", statusOf(order.id()));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT cancellation_reason FROM orders WHERE id = ?",
                String.class,
                order.id()
        ));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = 'OrderCreated'",
                Integer.class,
                order.id()
        ));
        assertEquals(alertsBefore + 1.0, meterRegistry.get("orders.pending.stale.detected").counter().count());
    }

    @Test
    void keepsFreshPendingOrderAndDoesNotCountItAsStale() {
        OrderResult order = createOrder();

        orderTimeoutScheduler.alertStalePendingOrders();

        assertEquals("PENDING", statusOf(order.id()));
        assertEquals(0.0, meterRegistry.get("orders.pending.stale").gauge().value());
    }

    @Test
    void latePaymentResultCanStillConfirmAnOldPendingOrder() {
        OrderResult order = createOrder();
        makeOld(order.id());
        orderTimeoutScheduler.alertStalePendingOrders();

        paymentResultHandler.handle(paymentEvent(order, "PaymentSucceeded", "SUCCEEDED"));

        assertEquals("CONFIRMED", statusOf(order.id()));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_conflicts WHERE order_id = ?",
                Integer.class,
                order.id()
        ));
    }

    @Test
    void paymentBeforeAlertRemainsConfirmed() {
        OrderResult order = createOrder();
        paymentResultHandler.handle(paymentEvent(order, "PaymentSucceeded", "SUCCEEDED"));
        makeOld(order.id());

        orderTimeoutScheduler.alertStalePendingOrders();

        assertEquals("CONFIRMED", statusOf(order.id()));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT cancellation_reason FROM orders WHERE id = ?",
                String.class,
                order.id()
        ));
    }

    private OrderResult createOrder() {
        return orderService.createOrder(new CreateOrderCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "USD",
                List.of(new CreateOrderItemCommand(StubProductCatalog.COFFEE_ID, 1))
        ), UUID.randomUUID().toString()).order();
    }

    private void makeOld(UUID orderId) {
        jdbcTemplate.update(
                "UPDATE orders SET created_at = CURRENT_TIMESTAMP - INTERVAL '16 minutes' WHERE id = ?",
                orderId
        );
    }

    private String statusOf(UUID orderId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM orders WHERE id = ?",
                String.class,
                orderId
        );
    }

    private PaymentResultEvent paymentEvent(OrderResult order, String eventType, String status) {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                eventType,
                UUID.randomUUID(),
                order.id(),
                order.customerId(),
                status,
                new BigDecimal("21.25"),
                "USD",
                "gw-test",
                null,
                Instant.now()
        );
    }
}
