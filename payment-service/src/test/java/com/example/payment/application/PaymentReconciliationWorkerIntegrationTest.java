package com.example.payment.application;

import com.example.payment.TestcontainersConfiguration;
import com.example.payment.domain.PaymentAttempt;
import com.example.payment.gateway.PaymentGateway;
import com.example.payment.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.retry.reconciliation-poll-interval=1h",
        "app.outbox.poll-interval=1h"
})
class PaymentReconciliationWorkerIntegrationTest {

    @Autowired
    private PaymentReconciliationWorker paymentReconciliationWorker;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentGateway paymentGateway;

    @Autowired
    private PaymentChargeFactory paymentChargeFactory;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void completesPaymentWhenLookupFindsStoredCharge() {
        PaymentAttempt attempt = insertReconciliationRequiredPayment();
        paymentGateway.charge(paymentChargeFactory.create(attempt), attempt.idempotencyKey());

        paymentReconciliationWorker.reconcilePayments();

        assertEquals("SUCCEEDED", statusOf(attempt.paymentId()));
        assertEquals("PaymentSucceeded", outboxValue(attempt.paymentId(), "eventType"));
        assertEquals("SUCCEEDED", outboxValue(attempt.paymentId(), "status"));
    }

    @Test
    void failsPaymentWhenLookupFindsNoCharge() {
        PaymentAttempt attempt = insertReconciliationRequiredPayment();

        paymentReconciliationWorker.reconcilePayments();

        assertEquals("FAILED", statusOf(attempt.paymentId()));
        assertEquals("PaymentFailed", outboxValue(attempt.paymentId(), "eventType"));
        assertEquals(
                "Payment gateway confirmed no charge for the idempotency key",
                outboxValue(attempt.paymentId(), "failureReason")
        );
    }

    private PaymentAttempt insertReconciliationRequiredPayment() {
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID mandateId = UUID.randomUUID();
        String token = "pm_test_recon_" + paymentMethodId;
        String providerMandateId = "mandate_test_" + token;
        String networkTransactionId = "nti_test_" + token;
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
                token,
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
                    initiator, stored_credential_reason, stored_credential_usage,
                    charge_deadline_at, reconciliation_attempts
                )
                VALUES (?, ?, ?, ?, 42.50, 'USD', 'RECONCILIATION_REQUIRED', ?, 1,
                        CURRENT_TIMESTAMP - INTERVAL '1 hour', NULL,
                        ?, ?, ?, ?, 'MERCHANT', 'UNSCHEDULED', 'SUBSEQUENT',
                        CURRENT_TIMESTAMP + INTERVAL '15 minutes', 0)
                """,
                paymentId,
                orderId,
                sourceEventId,
                customerId,
                idempotencyKey,
                paymentMethodId,
                token,
                mandateId,
                networkTransactionId
        );
        return paymentRepository.findAttemptById(paymentId).orElseThrow();
    }

    private String statusOf(UUID paymentId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM payments WHERE id = ?",
                String.class,
                paymentId
        );
    }

    private String outboxValue(UUID paymentId, String field) {
        return jdbcTemplate.queryForObject(
                "SELECT payload->>? FROM payment_result_outbox WHERE payment_id = ?",
                String.class,
                field,
                paymentId
        );
    }
}
