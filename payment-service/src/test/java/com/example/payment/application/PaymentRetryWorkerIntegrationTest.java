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

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.gateway.stub.fail-first-attempts=3",
        "app.retry.poll-interval=100ms"
})
class PaymentRetryWorkerIntegrationTest {

    @Autowired
    private OrderCreatedHandler orderCreatedHandler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void retriesGatewayChargeWithStableIdempotencyKey() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = OrderEventFixtures.orderCreatedMessage(eventId, orderId);
        OrderEvent event = jsonMapper.readValue(message, OrderEvent.class);
        insertActivePaymentMethod(event.payload().paymentMethodId(), event.payload().customerId());
        orderCreatedHandler.handle(event, message);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertEquals(
                        "SUCCEEDED",
                        jdbcTemplate.queryForObject(
                                "SELECT status FROM payments WHERE order_id = ?",
                                String.class,
                                orderId
                        )
                )
        );

        assertEquals(
                2,
                jdbcTemplate.queryForObject(
                        "SELECT attempt_count FROM payments WHERE order_id = ?",
                        Integer.class,
                        orderId
                )
        );
        assertEquals(
                "payment:" + eventId,
                jdbcTemplate.queryForObject(
                        "SELECT idempotency_key FROM payments WHERE order_id = ?",
                        String.class,
                        orderId
                )
        );

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertEquals(
                        "PaymentSucceeded",
                        jdbcTemplate.queryForObject(
                                "SELECT payload->>'eventType' FROM payment_result_outbox "
                                        + "WHERE payment_id = (SELECT id FROM payments WHERE order_id = ?)",
                                String.class,
                                orderId
                        )
                )
        );
    }

    private void insertActivePaymentMethod(UUID paymentMethodId, UUID customerId) {
        UUID mandateId = UUID.randomUUID();
        String providerPaymentMethodId = "pm_test_" + paymentMethodId;
        String providerMandateId = "mandate_test_" + providerPaymentMethodId;
        String networkTransactionId = "nti_test_" + providerPaymentMethodId;
        jdbcTemplate.update("""
                INSERT INTO payment_methods (
                    id, customer_id, provider, provider_customer_id,
                    provider_payment_method_id, token_type, brand, last4,
                    exp_month, exp_year, status, is_default, idempotency_key
                )
                VALUES (?, ?, 'MOCK_PSP', ?, ?, 'PSP_TOKEN', 'visa', '4242',
                        12, 2030, 'ACTIVE', TRUE, ?)
                """,
                paymentMethodId,
                customerId,
                customerId.toString(),
                providerPaymentMethodId,
                "setup:" + paymentMethodId
        );
        jdbcTemplate.update("""
                INSERT INTO payment_mandates (
                    id, payment_method_id, provider_mandate_id, type, status,
                    consent_at, terms_version, initial_network_transaction_id,
                    authentication_status
                )
                VALUES (?, ?, ?, 'UNSCHEDULED', 'ACTIVE',
                        CURRENT_TIMESTAMP, '2026-12', ?, 'NOT_REQUIRED')
                """,
                mandateId,
                paymentMethodId,
                providerMandateId,
                networkTransactionId
        );
    }

    @Test
    void marksPaymentFailedWhenAttemptsAreExhausted() {
        UUID orderId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO inbox_events (event_id, event_type, aggregate_type, aggregate_id, payload)
                VALUES (?, 'OrderCreated', 'Order', ?, '{}'::jsonb)
                """,
                sourceEventId,
                orderId
        );
        jdbcTemplate.update("""
                INSERT INTO payments (
                    id, order_id, source_event_id, customer_id, amount, currency, status,
                    idempotency_key, attempt_count, next_attempt_at
                )
                VALUES (?, ?, ?, ?, 42.50, 'USD', 'PENDING', ?, 10,
                        CURRENT_TIMESTAMP - INTERVAL '1 second')
                """,
                paymentId,
                orderId,
                sourceEventId,
                UUID.randomUUID(),
                "payment:" + sourceEventId
        );

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertEquals(
                        "FAILED",
                        jdbcTemplate.queryForObject(
                                "SELECT status FROM payments WHERE id = ?",
                                String.class,
                                paymentId
                        )
                )
        );

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertEquals(
                        "PaymentFailed",
                        jdbcTemplate.queryForObject(
                                "SELECT payload->>'eventType' FROM payment_result_outbox WHERE payment_id = ?",
                                String.class,
                                paymentId
                        )
                )
        );
    }
}
