package com.example.payment.application;

import com.example.payment.TestcontainersConfiguration;
import com.example.payment.domain.PaymentAttempt;
import com.example.payment.gateway.PaymentGatewayResult;
import com.example.payment.messaging.OrderEventFixtures;
import com.example.payment.messaging.contract.OrderEvent;
import com.example.payment.outbox.PaymentResultOutboxRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.retry.reconciliation-poll-interval=1h",
        "app.outbox.poll-interval=1h"
})
class PaymentMetricsIntegrationTest {

    @Autowired
    private OrderCreatedHandler orderCreatedHandler;

    @Autowired
    private PaymentProcessingService paymentProcessingService;

    @Autowired
    private PaymentRetryWorker paymentRetryWorker;

    @Autowired
    private PaymentResultOutboxRepository outboxRepository;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void duplicateOrderEventIncrementsDuplicatesAndCreationMetrics() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = OrderEventFixtures.orderCreatedMessage(eventId, orderId);
        OrderEvent event = jsonMapper.readValue(message, OrderEvent.class);

        double createdBefore = counter("payments.created", "currency", "USD");
        double duplicatesBefore = counter("payments.inbox.duplicates");

        orderCreatedHandler.handle(event, message);
        orderCreatedHandler.handle(event, message);

        assertEquals(createdBefore + 1.0, counter("payments.created", "currency", "USD"));
        assertEquals(duplicatesBefore + 1.0, counter("payments.inbox.duplicates"));

        Timer creationDuration = meterRegistry.find("payments.creation.duration").timer();
        assertNotNull(creationDuration);
        assertTrue(creationDuration.count() >= 2);
    }

    @Test
    void successfulPaymentIncrementsCompletedStatus() {
        PaymentAttempt attempt = insertPayment("PROCESSING", 1, false);
        double completedBefore = counter(
                "payments.processing.completed", "status", "SUCCEEDED");
        double failedBefore = counter("payments.processing.failed", "reason", "permanent_error");

        paymentProcessingService.complete(
                attempt,
                new PaymentGatewayResult(PaymentGatewayResult.Status.APPROVED, "gateway-1")
        );

        assertEquals(completedBefore + 1.0, counter(
                "payments.processing.completed", "status", "SUCCEEDED"));
        assertEquals(failedBefore, counter("payments.processing.failed", "reason", "permanent_error"));
    }

    @Test
    void exhaustedRetryRequiresReconciliationInsteadOfClaimingThePaymentFailed() {
        PaymentAttempt attempt = insertPayment("PROCESSING", 10, false);
        double reconciliationBefore = counter(
                "payments.processing.reconciliation_required", "reason", "reconciliation_required");

        boolean reconciliationRequired = paymentProcessingService.retry(attempt, "Gateway unavailable");

        assertTrue(reconciliationRequired);
        assertEquals(reconciliationBefore + 1.0, counter(
                "payments.processing.reconciliation_required", "reason", "reconciliation_required"));
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM payment_result_outbox WHERE payment_id = ?",
                        Integer.class,
                        attempt.paymentId()
                )
        );
    }

    @Test
    void expiredProcessingLeaseRequiresReconciliation() {
        PaymentAttempt attempt = insertPayment("PROCESSING", 10, true);

        paymentProcessingService.claimDuePayments();

        assertEquals(
                "RECONCILIATION_REQUIRED",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
    }

    @Test
    void gatewayResultIsCounted() {
        insertPayment("PENDING", 0, false);
        double approvedBefore = counter("payments.gateway.requests", "result", "approved");
        double completedBefore = counter(
                "payments.processing.completed", "status", "SUCCEEDED");

        paymentRetryWorker.processDuePayments();

        assertTrue(counter("payments.gateway.requests", "result", "approved") >= approvedBefore + 1.0);
        assertTrue(counter(
                "payments.processing.completed", "status", "SUCCEEDED") >= completedBefore + 1.0);

        Timer attemptDuration = meterRegistry.find("payments.processing.attempt.duration")
                .tag("outcome", "succeeded")
                .timer();
        assertNotNull(attemptDuration);
        assertTrue(attemptDuration.count() >= 1);
    }

    @Test
    void pendingOutboxGaugeIsRegisteredAndTracksRepositoryCount() {
        assertNotNull(meterRegistry.find("payments.outbox.pending").gauge());
        assertEquals(
                (double) outboxRepository.countPending(),
                meterRegistry.get("payments.outbox.pending").gauge().value()
        );
    }

    @Test
    void manualReconciliationGaugesAreRegistered() {
        assertNotNull(meterRegistry.find("payments.reconciliation.pending").gauge());
        assertNotNull(meterRegistry.find("payments.manual.reconciliation.pending").gauge());
        assertNotNull(meterRegistry.find("payments.manual.reconciliation.oldest.age.seconds").gauge());
        assertNotNull(meterRegistry.find("payments.reconciling.stuck").gauge());
    }

    private PaymentAttempt insertPayment(String status, int attemptCount, boolean expiredLease) {
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID mandateId = UUID.randomUUID();
        String providerPaymentMethodId = "pm_test_" + paymentMethodId;
        String providerMandateId = "mandate_test_" + providerPaymentMethodId;
        String networkTransactionId = "nti_test_" + providerPaymentMethodId;
        String idempotencyKey = "payment:" + sourceEventId;

        jdbcTemplate.update("""
                INSERT INTO inbox_events (event_id, event_type, aggregate_type, aggregate_id, payload)
                VALUES (?, 'OrderCreated', 'Order', ?, '{}'::jsonb)
                """,
                sourceEventId,
                orderId
        );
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
        jdbcTemplate.update("""
                INSERT INTO payments (
                    id, order_id, source_event_id, customer_id, amount, currency, status,
                    idempotency_key, attempt_count, next_attempt_at, processing_started_at,
                    payment_method_id, payment_method_token, mandate_id, network_transaction_id,
                    initiator, stored_credential_reason, stored_credential_usage
                )
                VALUES (?, ?, ?, ?, 42.50, 'USD', ?, ?, ?,
                        CURRENT_TIMESTAMP - INTERVAL '1 second',
                        CASE
                            WHEN ? = 'PENDING' THEN NULL
                            WHEN ? THEN CURRENT_TIMESTAMP - INTERVAL '5 seconds'
                            ELSE CURRENT_TIMESTAMP
                        END,
                        ?, ?, ?, ?, 'MERCHANT', 'UNSCHEDULED', 'SUBSEQUENT')
                """,
                paymentId,
                orderId,
                sourceEventId,
                customerId,
                status,
                idempotencyKey,
                attemptCount,
                status,
                expiredLease,
                paymentMethodId,
                providerPaymentMethodId,
                mandateId,
                networkTransactionId
        );

        return new PaymentAttempt(
                paymentId,
                orderId,
                customerId,
                new BigDecimal("42.50"),
                "USD",
                idempotencyKey,
                attemptCount,
                null,
                paymentMethodId.toString(),
                "pm_test_" + paymentMethodId,
                mandateId.toString(),
                networkTransactionId,
                "UNSCHEDULED"
        );
    }

    private double counter(String name, String... tags) {
        Counter counter = meterRegistry.find(name).tags(tags).counter();
        return counter == null ? 0.0 : counter.count();
    }
}
