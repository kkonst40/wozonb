package com.example.payment.application;

import com.example.payment.TestcontainersConfiguration;
import com.example.payment.messaging.OrderEventFixtures;
import com.example.payment.messaging.contract.OrderEvent;
import io.micrometer.core.instrument.MeterRegistry;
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
        "app.gateway.stub.lose-responses-after-charge=100",
        "app.retry.poll-interval=25ms",
        "app.retry.reconciliation-poll-interval=25ms",
        "app.retry.max-duration=2s",
        "app.retry.gateway-attempt-budget=500ms",
        "app.retry.max-attempts=100",
        "app.retry.base-delay=50ms",
        "app.retry.max-delay=100ms",
        "app.retry.processing-lease=1s",
        "app.retry.reconciliation-retry-base-delay=50ms",
        "app.retry.reconciliation-retry-max-delay=100ms",
        "app.outbox.poll-interval=1h"
})
class PaymentReconciliationIntegrationTest {

    @Autowired
    private OrderCreatedHandler orderCreatedHandler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void resolvesStoredChargeWithLookupBeforeNextChargeRetry() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = OrderEventFixtures.orderCreatedMessage(eventId, orderId);
        OrderEvent event = jsonMapper.readValue(
                message,
                OrderEvent.class
        );
        insertActivePaymentMethod(event.payload().paymentMethodId(), event.payload().customerId());
        orderCreatedHandler.handle(event, message);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertEquals("SUCCEEDED", paymentStatus(orderId))
        );

        assertEquals(
                "PaymentSucceeded",
                jdbcTemplate.queryForObject(
                        "SELECT payload->>'eventType' FROM payment_result_outbox "
                                + "WHERE payment_id = (SELECT id FROM payments WHERE order_id = ?)",
                        String.class,
                        orderId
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
                0,
                jdbcTemplate.queryForObject(
                        "SELECT reconciliation_attempts FROM payments WHERE order_id = ?",
                        Integer.class,
                        orderId
                )
        );

        double transientRequests = counter("payments.gateway.requests", "result", "transient_error");
        await().during(Duration.ofMillis(250)).atMost(Duration.ofSeconds(2)).untilAsserted(() ->
                assertEquals(transientRequests,
                        counter("payments.gateway.requests", "result", "transient_error"))
        );
    }

    private String paymentStatus(UUID orderId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM payments WHERE order_id = ?",
                String.class,
                orderId
        );
    }

    private double counter(String name, String... tags) {
        var counter = meterRegistry.find(name).tags(tags).counter();
        return counter == null ? 0.0 : counter.count();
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
}
