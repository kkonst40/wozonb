package com.example.payment.application;

import com.example.payment.TestcontainersConfiguration;
import com.example.payment.messaging.OrderEventFixtures;
import com.example.payment.messaging.contract.OrderEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.retry.reconciliation-poll-interval=1h",
        "app.outbox.poll-interval=1h"
})
class OrderCreatedHandlerInvalidPaymentIntegrationTest {

    @Autowired
    private OrderCreatedHandler orderCreatedHandler;

    @Autowired
    private PaymentRetryWorker paymentRetryWorker;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void failsPaymentWithoutCallingGatewayWhenPaymentMethodIsUnknown() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = OrderEventFixtures.orderCreatedMessage(eventId, orderId);
        OrderEvent event = jsonMapper.readValue(message, OrderEvent.class);

        orderCreatedHandler.handle(event, message);

        UUID paymentId = jdbcTemplate.queryForObject(
                "SELECT id FROM payments WHERE order_id = ?",
                UUID.class,
                orderId
        );
        jdbcTemplate.update(
                "UPDATE payments SET next_attempt_at = CURRENT_TIMESTAMP - INTERVAL '1 hour' WHERE id = ?",
                paymentId
        );
        assertEquals("PENDING", jdbcTemplate.queryForObject(
                "SELECT status FROM payments WHERE id = ?",
                String.class,
                paymentId
        ));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT payment_method_id FROM payments WHERE id = ?",
                UUID.class,
                paymentId
        ));
        assertEquals(
                "Payment method not found for customer",
                jdbcTemplate.queryForObject(
                        "SELECT last_error FROM payments WHERE id = ?",
                        String.class,
                        paymentId
                )
        );

        paymentRetryWorker.processDuePayments();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertEquals("FAILED", jdbcTemplate.queryForObject(
                        "SELECT status FROM payments WHERE id = ?",
                        String.class,
                        paymentId
                ))
        );
        assertEquals("PaymentFailed", jdbcTemplate.queryForObject(
                "SELECT payload->>'eventType' FROM payment_result_outbox WHERE payment_id = ?",
                String.class,
                paymentId
        ));
        assertEquals(
                "Payment method not found for customer",
                jdbcTemplate.queryForObject(
                        "SELECT payload->>'failureReason' FROM payment_result_outbox WHERE payment_id = ?",
                        String.class,
                        paymentId
                )
        );
    }
}
