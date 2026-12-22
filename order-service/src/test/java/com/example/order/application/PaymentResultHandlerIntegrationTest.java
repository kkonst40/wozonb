package com.example.order.application;

import com.example.order.TestcontainersConfiguration;
import com.example.order.catalog.StubProductCatalog;
import com.example.order.messaging.contract.PaymentResultEvent;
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
import static org.junit.jupiter.api.Assertions.assertThrows;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PaymentResultHandlerIntegrationTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private PaymentResultHandler paymentResultHandler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void paymentSucceededConfirmsOrderAndDuplicateEventIsIgnored() {
        OrderResult order = createTestOrder("USD");
        PaymentResultEvent event = paymentEvent(order.id(), "PaymentSucceeded", "SUCCEEDED", "21.25", "USD");

        paymentResultHandler.handle(event);
        paymentResultHandler.handle(event);

        assertEquals(
                "CONFIRMED",
                jdbcTemplate.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, order.id())
        );
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM processed_payment_events WHERE event_id = ?",
                        Integer.class,
                        event.eventId()
                )
        );
    }

    @Test
    void declinedPaymentCancelsOrder() {
        OrderResult order = createTestOrder("USD");
        PaymentResultEvent event = paymentEvent(order.id(), "PaymentFailed", "DECLINED", "21.25", "USD");

        paymentResultHandler.handle(event);

        assertEquals(
                "CANCELLED",
                jdbcTemplate.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, order.id())
        );
    }

    @Test
    void paymentTimeoutCancelsPendingOrderWithTimeoutReason() {
        OrderResult order = createTestOrder("USD");
        UUID customerId = jdbcTemplate.queryForObject(
                "SELECT customer_id FROM orders WHERE id = ?",
                UUID.class,
                order.id()
        );
        PaymentResultEvent timeout = new PaymentResultEvent(
                UUID.randomUUID(),
                "PaymentTimedOut",
                UUID.randomUUID(),
                order.id(),
                customerId,
                "TIMED_OUT",
                new BigDecimal("21.25"),
                "USD",
                null,
                "Payment gateway outcome remains unknown",
                Instant.now()
        );

        paymentResultHandler.handle(timeout);

        assertEquals(
                "CANCELLED",
                jdbcTemplate.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, order.id())
        );
        assertEquals(
                "PAYMENT_TIMEOUT",
                jdbcTemplate.queryForObject(
                        "SELECT cancellation_reason FROM orders WHERE id = ?",
                        String.class,
                        order.id()
                )
        );
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM payment_conflicts WHERE order_id = ?",
                        Integer.class,
                        order.id()
                )
        );
    }

    @Test
    void paymentWithMismatchedAmountIsRejectedWithoutChangingOrder() {
        OrderResult order = createTestOrder("USD");
        PaymentResultEvent event = paymentEvent(order.id(), "PaymentSucceeded", "SUCCEEDED", "10.00", "USD");

        assertThrows(PermanentPaymentResultException.class, () -> paymentResultHandler.handle(event));

        assertEquals(
                "PENDING",
                jdbcTemplate.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, order.id())
        );
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM processed_payment_events WHERE event_id = ?",
                        Integer.class,
                        event.eventId()
                )
        );
    }

    @Test
    void succeededAfterCancelledCreatesConflictAndKeepsOrderCancelled() {
        OrderResult order = createTestOrder("USD");
        paymentResultHandler.handle(paymentEvent(order.id(), "PaymentFailed", "DECLINED", "21.25", "USD"));
        PaymentResultEvent succeeded = paymentEvent(order.id(), "PaymentSucceeded", "SUCCEEDED", "21.25", "USD");

        paymentResultHandler.handle(succeeded);

        assertEquals(
                "CANCELLED",
                jdbcTemplate.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, order.id())
        );
        assertEquals(
                "SUCCEEDED_AFTER_CANCELLED",
                jdbcTemplate.queryForObject(
                        "SELECT reason FROM payment_conflicts WHERE event_id = ?",
                        String.class,
                        succeeded.eventId()
                )
        );
        assertEquals(
                2,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM processed_payment_events WHERE order_id = ?",
                        Integer.class,
                        order.id()
                )
        );
    }

    @Test
    void failedAfterConfirmedCreatesConflictAndKeepsOrderConfirmed() {
        OrderResult order = createTestOrder("USD");
        paymentResultHandler.handle(paymentEvent(order.id(), "PaymentSucceeded", "SUCCEEDED", "21.25", "USD"));
        PaymentResultEvent failed = paymentEvent(order.id(), "PaymentFailed", "FAILED", "21.25", "USD");

        paymentResultHandler.handle(failed);

        assertEquals(
                "CONFIRMED",
                jdbcTemplate.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, order.id())
        );
        assertEquals(
                "FAILED_AFTER_CONFIRMED",
                jdbcTemplate.queryForObject(
                        "SELECT reason FROM payment_conflicts WHERE event_id = ?",
                        String.class,
                        failed.eventId()
                )
        );
    }

    @Test
    void matchingTerminalStatusDoesNotCreateConflict() {
        OrderResult order = createTestOrder("USD");
        paymentResultHandler.handle(paymentEvent(order.id(), "PaymentSucceeded", "SUCCEEDED", "21.25", "USD"));
        paymentResultHandler.handle(paymentEvent(order.id(), "PaymentSucceeded", "SUCCEEDED", "21.25", "USD"));

        assertEquals(
                "CONFIRMED",
                jdbcTemplate.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, order.id())
        );
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM payment_conflicts WHERE order_id = ?",
                        Integer.class,
                        order.id()
                )
        );
    }

    private OrderResult createTestOrder(String currency) {
        return orderService.createOrder(new CreateOrderCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                currency,
                List.of(new CreateOrderItemCommand(StubProductCatalog.COFFEE_ID, 1))
        ), UUID.randomUUID().toString()).order();
    }

    private PaymentResultEvent paymentEvent(
            UUID orderId,
            String eventType,
            String status,
            String amount,
            String currency
    ) {
        UUID customerId = jdbcTemplate.queryForObject(
                "SELECT customer_id FROM orders WHERE id = ?",
                UUID.class,
                orderId
        );
        return new PaymentResultEvent(
                UUID.randomUUID(),
                eventType,
                UUID.randomUUID(),
                orderId,
                customerId,
                status,
                new BigDecimal(amount),
                currency,
                null,
                "DECLINED".equals(status) ? "Payment declined" : null,
                Instant.now()
        );
    }

}
