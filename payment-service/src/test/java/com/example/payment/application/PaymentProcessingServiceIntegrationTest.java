package com.example.payment.application;

import com.example.payment.TestcontainersConfiguration;
import com.example.payment.domain.PaymentAttempt;
import com.example.payment.gateway.CardDetails;
import com.example.payment.gateway.PaymentGatewayResult;
import com.example.payment.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.retry.reconciliation-poll-interval=1h",
        "app.outbox.poll-interval=1h",
        "app.retry.base-delay=1s",
        "app.retry.max-delay=5s",
        "app.retry.reconciliation-max-attempts=2"
})
class PaymentProcessingServiceIntegrationTest {

    @Autowired
    private PaymentProcessingService paymentProcessingService;

    @Autowired
    private PaymentReconciliationWorker paymentReconciliationWorker;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void marksPaymentSucceededAndEnqueuesResult() {
        PaymentAttempt attempt = insertProcessingPayment(1);

        paymentProcessingService.complete(
                attempt,
                new PaymentGatewayResult(PaymentGatewayResult.Status.APPROVED, "gateway-123")
        );

        assertEquals(
                "SUCCEEDED",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
        assertEquals(
                "gateway-123",
                jdbcTemplate.queryForObject(
                        "SELECT gateway_reference FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
        assertEquals("PaymentSucceeded", outboxValue(attempt.paymentId(), "eventType"));
        assertEquals("SUCCEEDED", outboxValue(attempt.paymentId(), "status"));
    }

    @Test
    void storesGatewayAuthorizationAndMaskedCardDetails() {
        PaymentAttempt attempt = insertProcessingPayment(1);

        paymentProcessingService.complete(
                attempt,
                new PaymentGatewayResult(
                        PaymentGatewayResult.Status.APPROVED,
                        "ch_1",
                        "pay_1",
                        "A1B2C3",
                        null,
                        "nti_1",
                        new CardDetails("visa", "4242", 12, 2030, null, "fp_1"),
                        "NOT_REQUIRED"
                )
        );

        assertEquals("pay_1", jdbcTemplate.queryForObject(
                "SELECT gateway_payment_id FROM payments WHERE id = ?",
                String.class,
                attempt.paymentId()
        ));
        assertEquals("A1B2C3", jdbcTemplate.queryForObject(
                "SELECT authorization_code FROM payments WHERE id = ?",
                String.class,
                attempt.paymentId()
        ));
        assertEquals("nti_1", jdbcTemplate.queryForObject(
                "SELECT network_transaction_id FROM payments WHERE id = ?",
                String.class,
                attempt.paymentId()
        ));
        assertEquals("4242", jdbcTemplate.queryForObject(
                "SELECT card_last4 FROM payments WHERE id = ?",
                String.class,
                attempt.paymentId()
        ));
    }

    @Test
    void marksPaymentDeclinedAndEnqueuesFailureResult() {
        PaymentAttempt attempt = insertProcessingPayment(1);

        paymentProcessingService.complete(
                attempt,
                new PaymentGatewayResult(PaymentGatewayResult.Status.DECLINED, null)
        );

        assertEquals(
                "DECLINED",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
        assertEquals("PaymentFailed", outboxValue(attempt.paymentId(), "eventType"));
        assertEquals("DECLINED", outboxValue(attempt.paymentId(), "status"));
        assertEquals("Payment declined by gateway", outboxValue(attempt.paymentId(), "failureReason"));
    }

    @Test
    void schedulesRetryWithBackoffUntilAttemptsAreExhausted() {
        PaymentAttempt attempt = insertProcessingPayment(1);

        paymentProcessingService.retry(attempt, "Gateway unavailable");

        assertEquals(
                "PENDING",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
        assertEquals(
                "Gateway unavailable",
                jdbcTemplate.queryForObject(
                        "SELECT last_error FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
        assertTrue(jdbcTemplate.queryForObject(
                "SELECT next_attempt_at > CURRENT_TIMESTAMP FROM payments WHERE id = ?",
                Boolean.class,
                attempt.paymentId()
        ));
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
    void movesPaymentToReconciliationWhenRetriesAreExhausted() {
        PaymentAttempt attempt = insertProcessingPayment(10);

        paymentProcessingService.retry(attempt, "Gateway unavailable");

        assertEquals(
                "RECONCILIATION_REQUIRED",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM payment_result_outbox WHERE payment_id = ?",
                        Integer.class,
                        attempt.paymentId()
                )
        );
        assertEquals(
                "Gateway unavailable",
                jdbcTemplate.queryForObject(
                        "SELECT last_error FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
    }

    @Test
    void marksPaymentFailedOnPermanentGatewayError() {
        PaymentAttempt attempt = insertProcessingPayment(1);

        paymentProcessingService.fail(attempt, "Invalid card");

        assertEquals(
                "FAILED",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
        assertEquals("PaymentFailed", outboxValue(attempt.paymentId(), "eventType"));
        assertEquals("Invalid card", outboxValue(attempt.paymentId(), "failureReason"));
    }

    @Test
    void claimsPendingPaymentsAndMarksThemProcessing() {
        PaymentAttempt attempt = insertPendingPayment();

        List<PaymentAttempt> claimed = paymentProcessingService.claimDuePayments();

        assertTrue(claimed.stream().anyMatch(candidate -> candidate.paymentId().equals(attempt.paymentId())));
        assertEquals(
                "PROCESSING",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT attempt_count FROM payments WHERE id = ?",
                        Integer.class,
                        attempt.paymentId()
                )
        );
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT claim_token FROM payments WHERE id = ?",
                UUID.class,
                attempt.paymentId()
        ));
    }

    @Test
    void rejectsCompletionWithStaleClaimToken() {
        PaymentAttempt attempt = insertProcessingPayment(1);
        jdbcTemplate.update(
                "UPDATE payments SET claim_token = ? WHERE id = ?",
                UUID.randomUUID(),
                attempt.paymentId()
        );
        PaymentAttempt stale = new PaymentAttempt(
                attempt.paymentId(),
                attempt.orderId(),
                attempt.customerId(),
                attempt.amount(),
                attempt.currency(),
                attempt.idempotencyKey(),
                attempt.attemptCount(),
                attempt.lastError(),
                attempt.paymentMethodId(),
                attempt.paymentMethodToken(),
                attempt.mandateId(),
                attempt.providerMandateId(),
                attempt.initialNetworkTransactionId(),
                attempt.storedCredentialReason(),
                attempt.chargeDeadlineAt(),
                attempt.reconciliationAttemptCount(),
                UUID.randomUUID()
        );

        assertThrows(
                IllegalStateException.class,
                () -> paymentProcessingService.complete(
                        stale,
                        new PaymentGatewayResult(PaymentGatewayResult.Status.APPROVED, "gateway-stale")
                )
        );
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM payments WHERE id = ?",
                String.class,
                attempt.paymentId()
        ));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_result_outbox WHERE payment_id = ?",
                Integer.class,
                attempt.paymentId()
        ));
    }

    @Test
    void reconcilesExpiredProcessingLeaseBeforeEmittingFailure() {
        PaymentAttempt attempt = insertExpiredProcessingPayment(10);

        paymentProcessingService.claimDuePayments();

        assertEquals(
                "RECONCILIATION_REQUIRED",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM payment_result_outbox WHERE payment_id = ?",
                        Integer.class,
                        attempt.paymentId()
                )
        );

        paymentReconciliationWorker.reconcilePayments();

        assertEquals(
                "FAILED",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
        assertEquals("PaymentFailed", outboxValue(attempt.paymentId(), "eventType"));
        assertEquals("FAILED", outboxValue(attempt.paymentId(), "status"));
        assertEquals(
                "Payment gateway confirmed no charge for the idempotency key",
                outboxValue(attempt.paymentId(), "failureReason")
        );
    }

    @Test
    void movesReconciliationToManualAfterAutomaticAttemptLimit() {
        PaymentAttempt attempt = insertReconcilingPayment(2);

        paymentProcessingService.deferReconciliation(attempt, "Gateway still unknown");

        assertEquals(
                "MANUAL_RECONCILIATION_REQUIRED",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
        assertEquals(
                true,
                jdbcTemplate.queryForObject(
                        "SELECT manual_reconciliation_since IS NOT NULL FROM payments WHERE id = ?",
                        Boolean.class,
                        attempt.paymentId()
                )
        );
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM payment_result_outbox WHERE payment_id = ?",
                        Integer.class,
                        attempt.paymentId()
                )
        );
        assertEquals("PaymentTimedOut", outboxValue(attempt.paymentId(), "eventType"));
        assertEquals("TIMED_OUT", outboxValue(attempt.paymentId(), "status"));
        assertEquals("Gateway still unknown", outboxValue(attempt.paymentId(), "failureReason"));
    }

    @Test
    void movesAlreadyExhaustedReconciliationToManualBeforeClaim() {
        PaymentAttempt attempt = insertReconciliationRequiredPayment(2);

        List<PaymentAttempt> claimed = paymentProcessingService.claimDueReconciliation();

        assertEquals(
                "MANUAL_RECONCILIATION_REQUIRED",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM payments WHERE id = ?",
                        String.class,
                        attempt.paymentId()
                )
        );
        assertTrue(claimed.stream().noneMatch(candidate -> candidate.paymentId().equals(attempt.paymentId())));
        assertEquals("PaymentTimedOut", outboxValue(attempt.paymentId(), "eventType"));
        assertEquals("TIMED_OUT", outboxValue(attempt.paymentId(), "status"));
        assertTrue(paymentRepository.hasTimedOutResult(attempt.paymentId()));
    }

    @Test
    void manualResolutionAfterTimeoutDoesNotEnqueueSecondPaymentResult() {
        PaymentAttempt attempt = insertReconciliationRequiredPayment(2);
        List<PaymentAttempt> claimed = paymentProcessingService.claimDueReconciliation();
        assertTrue(claimed.stream().noneMatch(candidate -> candidate.paymentId().equals(attempt.paymentId())));
        assertEquals("PaymentTimedOut", outboxValue(attempt.paymentId(), "eventType"));

        PaymentAttempt manualAttempt = paymentProcessingService.claimManualReconciliation(
                attempt.paymentId(), "operator", "refund review"
        ).orElseThrow();
        PaymentGatewayResult approved = new PaymentGatewayResult(
                PaymentGatewayResult.Status.APPROVED, "gateway-manual"
        );
        paymentProcessingService.complete(manualAttempt, approved);

        assertEquals("SUCCEEDED", jdbcTemplate.queryForObject(
                "SELECT status FROM payments WHERE id = ?",
                String.class,
                attempt.paymentId()
        ));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_result_outbox WHERE payment_id = ?",
                Integer.class,
                attempt.paymentId()
        ));
        assertEquals("PaymentTimedOut", outboxValue(attempt.paymentId(), "eventType"));
    }

    private PaymentAttempt insertProcessingPayment(int attemptCount) {
        return insertPayment("PROCESSING", attemptCount);
    }

    private PaymentAttempt insertReconcilingPayment(int reconciliationAttempts) {
        PaymentAttempt base = insertPayment("RECONCILING", 1);
        jdbcTemplate.update(
                "UPDATE payments SET reconciliation_attempts = ? WHERE id = ?",
                reconciliationAttempts,
                base.paymentId()
        );
        return withReconciliationAttempts(base, reconciliationAttempts);
    }

    private PaymentAttempt insertReconciliationRequiredPayment(int reconciliationAttempts) {
        PaymentAttempt base = insertPayment("RECONCILIATION_REQUIRED", 1);
        jdbcTemplate.update(
                "UPDATE payments SET reconciliation_attempts = ? WHERE id = ?",
                reconciliationAttempts,
                base.paymentId()
        );
        return withReconciliationAttempts(base, reconciliationAttempts);
    }

    private PaymentAttempt withReconciliationAttempts(PaymentAttempt base, int reconciliationAttempts) {
        return new PaymentAttempt(
                base.paymentId(),
                base.orderId(),
                base.customerId(),
                base.amount(),
                base.currency(),
                base.idempotencyKey(),
                base.attemptCount(),
                base.lastError(),
                base.paymentMethodId(),
                base.paymentMethodToken(),
                base.mandateId(),
                base.providerMandateId(),
                base.initialNetworkTransactionId(),
                base.storedCredentialReason(),
                base.chargeDeadlineAt(),
                reconciliationAttempts
        );
    }

    private PaymentAttempt insertExpiredProcessingPayment(int attemptCount) {
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();
        String idempotencyKey = "payment:" + sourceEventId;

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
                    idempotency_key, attempt_count, next_attempt_at, processing_started_at
                )
                VALUES (?, ?, ?, ?, 42.50, 'USD', 'PROCESSING', ?, ?,
                        CURRENT_TIMESTAMP - INTERVAL '5 seconds',
                        CURRENT_TIMESTAMP - INTERVAL '5 seconds')
                """,
                paymentId,
                orderId,
                sourceEventId,
                UUID.randomUUID(),
                idempotencyKey,
                attemptCount
        );

        return new PaymentAttempt(
                paymentId,
                orderId,
                new BigDecimal("42.50"),
                "USD",
                idempotencyKey,
                attemptCount,
                null
        );
    }

    private PaymentAttempt insertPendingPayment() {
        return insertPayment("PENDING", 0);
    }

    private PaymentAttempt insertPayment(String status, int attemptCount) {
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();
        String idempotencyKey = "payment:" + sourceEventId;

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
                    idempotency_key, attempt_count, next_attempt_at, processing_started_at
                )
                VALUES (?, ?, ?, ?, 42.50, 'USD', ?, ?, ?,
                        CURRENT_TIMESTAMP - INTERVAL '1 second',
                        CASE WHEN ? = 'PROCESSING' THEN CURRENT_TIMESTAMP ELSE NULL END)
                """,
                paymentId,
                orderId,
                sourceEventId,
                UUID.randomUUID(),
                status,
                idempotencyKey,
                attemptCount,
                status
        );

        return new PaymentAttempt(
                paymentId,
                orderId,
                new BigDecimal("42.50"),
                "USD",
                idempotencyKey,
                attemptCount,
                null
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
