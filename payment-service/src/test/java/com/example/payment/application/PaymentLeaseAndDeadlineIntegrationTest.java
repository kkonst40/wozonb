package com.example.payment.application;

import com.example.payment.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.retry.reconciliation-poll-interval=1h",
        "app.outbox.poll-interval=1h",
        "app.retry.processing-lease=1s",
        "app.retry.gateway-attempt-budget=20s",
        "app.retry.max-attempts=10"
})
class PaymentLeaseAndDeadlineIntegrationTest {

    @Autowired
    private PaymentProcessingService paymentProcessingService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void reclaimsExpiredProcessingLeaseBelowAttemptLimit() {
        UUID paymentId = insertPayment(
                "PROCESSING",
                1,
                Instant.now().minusSeconds(5),
                Instant.now().plusSeconds(3600)
        );

        paymentProcessingService.claimDuePayments();

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertEquals(2, jdbcTemplate.queryForObject(
                        "SELECT attempt_count FROM payments WHERE id = ?",
                        Integer.class,
                        paymentId
                ))
        );
    }

    @Test
    void movesPendingPaymentToReconciliationWhenChargeDeadlineIsNear() {
        UUID paymentId = insertPayment(
                "PENDING",
                0,
                null,
                Instant.now().plusSeconds(1)
        );

        paymentProcessingService.claimDuePayments();

        assertEquals("RECONCILIATION_REQUIRED", statusOf(paymentId));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT reconciliation_attempts FROM payments WHERE id = ?",
                Integer.class,
                paymentId
        ));
    }

    private UUID insertPayment(
            String status,
            int attemptCount,
            Instant processingStartedAt,
            Instant chargeDeadline
    ) {
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();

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
                    idempotency_key, attempt_count, next_attempt_at, processing_started_at,
                    charge_deadline_at
                )
                VALUES (?, ?, ?, ?, 42.50, 'USD', ?, ?, ?,
                        CURRENT_TIMESTAMP - INTERVAL '1 hour', ?, ?)
                """,
                paymentId,
                orderId,
                sourceEventId,
                customerId,
                status,
                "payment:" + sourceEventId,
                attemptCount,
                processingStartedAt == null ? null : Timestamp.from(processingStartedAt),
                Timestamp.from(chargeDeadline)
        );
        return paymentId;
    }

    private String statusOf(UUID paymentId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM payments WHERE id = ?",
                String.class,
                paymentId
        );
    }
}
