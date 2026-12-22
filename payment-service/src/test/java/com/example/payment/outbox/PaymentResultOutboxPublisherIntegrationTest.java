package com.example.payment.outbox;

import com.example.payment.TestcontainersConfiguration;
import com.example.payment.messaging.contract.PaymentResultEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = "app.outbox.poll-interval=1h")
class PaymentResultOutboxPublisherIntegrationTest {

    @Autowired
    private PaymentResultOutboxPublisher outboxPublisher;

    @Autowired
    private PaymentResultOutboxRepository outboxRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void publishesPendingResultAndMarksItAsPublished() {
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID outboxEventId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();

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
                    idempotency_key, attempt_count, completed_at
                )
                VALUES (?, ?, ?, ?, 42.50, 'USD', 'SUCCEEDED', ?, 1, CURRENT_TIMESTAMP)
                """,
                paymentId,
                orderId,
                sourceEventId,
                UUID.randomUUID(),
                "payment:" + sourceEventId
        );

        PaymentResultEvent event = new PaymentResultEvent(
                outboxEventId,
                "PaymentSucceeded",
                paymentId,
                orderId,
                UUID.fromString("33333333-3333-3333-3333-333333333333"),
                "SUCCEEDED",
                new BigDecimal("42.50"),
                "USD",
                "stub-payment:test",
                null,
                Instant.parse("2026-11-28T16:55:00Z")
        );
        jdbcTemplate.update("""
                INSERT INTO payment_result_outbox (event_id, payment_id, event_type, payload)
                VALUES (?, ?, ?, ?::jsonb)
                """,
                outboxEventId,
                paymentId,
                event.eventType(),
                jsonMapper.writeValueAsString(event)
        );

        outboxPublisher.publishPendingEvents();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertNotNull(
                        jdbcTemplate.queryForObject(
                                "SELECT published_at FROM payment_result_outbox WHERE event_id = ?",
                                Instant.class,
                                outboxEventId
                        ),
                        "Outbox event should be marked as published"
                )
        );
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM payment_result_outbox WHERE event_id = ? AND published_at IS NOT NULL",
                        Integer.class,
                        outboxEventId
                )
        );
    }

    @Test
    void doesNotPublishEventBeforeItsAvailableAtTime() {
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID outboxEventId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();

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
                    idempotency_key, attempt_count, completed_at
                )
                VALUES (?, ?, ?, ?, 42.50, 'USD', 'FAILED', ?, 1, CURRENT_TIMESTAMP)
                """,
                paymentId,
                orderId,
                sourceEventId,
                UUID.randomUUID(),
                "payment:" + sourceEventId
        );
        jdbcTemplate.update("""
                INSERT INTO payment_result_outbox (event_id, payment_id, event_type, payload, available_at)
                VALUES (?, ?, 'PaymentFailed', '{}'::jsonb, CURRENT_TIMESTAMP + INTERVAL '1 hour')
                """,
                outboxEventId,
                paymentId
        );

        outboxPublisher.publishPendingEvents();

        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM payment_result_outbox WHERE event_id = ? AND published_at IS NOT NULL",
                        Integer.class,
                        outboxEventId
                )
        );
    }

    @Test
    void releasesClaimedEventForRetryAndRejectsStaleClaimToken() {
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID outboxEventId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();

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
                    idempotency_key, attempt_count, completed_at
                )
                VALUES (?, ?, ?, ?, 42.50, 'USD', 'SUCCEEDED', ?, 1, CURRENT_TIMESTAMP)
                """,
                paymentId,
                orderId,
                sourceEventId,
                UUID.randomUUID(),
                "payment:" + sourceEventId
        );
        PaymentResultEvent event = new PaymentResultEvent(
                outboxEventId,
                "PaymentSucceeded",
                paymentId,
                orderId,
                UUID.fromString("33333333-3333-3333-3333-333333333333"),
                "SUCCEEDED",
                new BigDecimal("42.50"),
                "USD",
                "stub-payment:test",
                null,
                Instant.now()
        );
        jdbcTemplate.update("""
                INSERT INTO payment_result_outbox (event_id, payment_id, event_type, payload, available_at)
                VALUES (?, ?, ?, ?::jsonb, CURRENT_TIMESTAMP - INTERVAL '10 minutes')
                """,
                outboxEventId,
                paymentId,
                event.eventType(),
                jsonMapper.writeValueAsString(event)
        );

        List<OutboxMessage> claimed = outboxRepository.claimBatch(Duration.ofMinutes(1), 1);
        OutboxMessage message = claimed.stream()
                .filter(candidate -> candidate.eventId().equals(outboxEventId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected outbox event to be claimed"));
        assertNotNull(message.claimToken());

        assertEquals(1, outboxRepository.releaseForRetry(message, Duration.ofSeconds(1), "boom"));

        Map<String, Object> row = jdbcTemplate.queryForMap("""
                SELECT claimed_at, claim_token, last_error,
                       available_at > CURRENT_TIMESTAMP AS available_in_future
                FROM payment_result_outbox
                WHERE event_id = ?
                """,
                outboxEventId
        );
        assertNull(row.get("claimed_at"));
        assertNull(row.get("claim_token"));
        assertEquals("boom", row.get("last_error"));
        assertEquals(Boolean.TRUE, row.get("available_in_future"));

        assertEquals(0, outboxRepository.releaseForRetry(message, Duration.ofSeconds(1), "boom"));
    }

}
