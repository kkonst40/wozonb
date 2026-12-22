package com.example.notification.outbox;

import com.example.notification.TestcontainersConfiguration;
import com.example.notification.messaging.contract.NotificationEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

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
@SpringBootTest(properties = {
        "app.outbox.poll-interval=1h",
        "app.outbox.batch-size=1000",
        "app.retry.poll-interval=1h"
})
class NotificationOutboxPublisherIntegrationTest {

    @Autowired
    private NotificationOutboxPublisher outboxPublisher;

    @Autowired
    private NotificationOutboxRepository outboxRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void publishesPendingEventAndMarksItAsPublished() {
        UUID notificationId = insertNotification("SENT");
        UUID outboxEventId = UUID.randomUUID();
        NotificationEvent event = notificationEvent(notificationId, outboxEventId);
        insertOutboxEvent(event, "CURRENT_TIMESTAMP");

        outboxPublisher.publishPendingEvents();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertNotNull(
                        jdbcTemplate.queryForObject(
                                "SELECT published_at FROM notification_outbox WHERE event_id = ?",
                                Instant.class,
                                outboxEventId
                        ),
                        "Outbox event should be marked as published"
                )
        );
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notification_outbox "
                                + "WHERE event_id = ? AND published_at IS NOT NULL",
                        Integer.class,
                        outboxEventId
                )
        );
    }

    @Test
    void doesNotPublishEventBeforeItsAvailableAtTime() {
        UUID notificationId = insertNotification("SENT");
        UUID outboxEventId = UUID.randomUUID();
        NotificationEvent event = notificationEvent(notificationId, outboxEventId);
        insertOutboxEvent(event, "CURRENT_TIMESTAMP + INTERVAL '1 hour'");

        outboxPublisher.publishPendingEvents();

        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notification_outbox "
                                + "WHERE event_id = ? AND published_at IS NOT NULL",
                        Integer.class,
                        outboxEventId
                )
        );
    }

    @Test
    void releasesClaimedEventForRetryAndRejectsStaleClaimToken() {        UUID notificationId = insertNotification("FAILED");
        UUID outboxEventId = UUID.randomUUID();
        NotificationEvent event = notificationEvent(notificationId, outboxEventId);
        insertOutboxEvent(event, "CURRENT_TIMESTAMP - INTERVAL '10 minutes'");

        List<OutboxMessage> claimed = outboxRepository.claimBatch(Duration.ofMinutes(1), 1000);
        OutboxMessage message = claimed.stream()
                .filter(candidate -> candidate.eventId().equals(outboxEventId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected outbox event to be claimed"));
        assertNotNull(message.claimToken());

        assertEquals(1, outboxRepository.releaseForRetry(message, Duration.ofSeconds(1), "boom"));

        Map<String, Object> row = jdbcTemplate.queryForMap("""
                SELECT claimed_at, claim_token, last_error,
                       available_at > CURRENT_TIMESTAMP AS available_in_future
                FROM notification_outbox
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

    @Test
    void doesNotCreateDuplicateOutboxRowsForSameNotificationAndEventType() {
        UUID notificationId = insertNotification("SENT");
        NotificationEvent first = notificationEvent(notificationId, UUID.randomUUID());
        NotificationEvent duplicate = notificationEvent(notificationId, UUID.randomUUID());

        outboxRepository.enqueue(first);
        outboxRepository.enqueue(duplicate);

        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox WHERE notification_id = ?",
                Integer.class,
                notificationId
        ));
    }

    private UUID insertNotification(String status) {
        UUID notificationId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO inbox_events (event_id, event_type, aggregate_type, aggregate_id, payload)
                VALUES (?, 'PaymentSucceeded', 'Payment', ?, '{}'::jsonb)
                """,
                sourceEventId,
                paymentId
        );
        jdbcTemplate.update("""
                INSERT INTO notifications (
                    id, order_id, payment_id, customer_id, source_event_id, idempotency_key,
                    channel, type, recipient, subject, body, status, attempt_count, next_attempt_at
                )
                VALUES (?, ?, ?, ?, ?, ?, 'EMAIL', 'PAYMENT_SUCCEEDED',
                        'customer@example.com', 'Subject', 'Body', ?, 1,
                        CURRENT_TIMESTAMP - INTERVAL '1 second')
                """,
                notificationId,
                orderId,
                paymentId,
                UUID.randomUUID(),
                sourceEventId,
                "notification:" + sourceEventId,
                status
        );
        return notificationId;
    }

    private NotificationEvent notificationEvent(UUID notificationId, UUID outboxEventId) {
        return new NotificationEvent(
                outboxEventId,
                "NotificationSent",
                notificationId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "PAYMENT_SUCCEEDED",
                "EMAIL",
                "customer@example.com",
                "SENT",
                null,
                Instant.now()
        );
    }

    private void insertOutboxEvent(NotificationEvent event, String availableAtExpression) {
        jdbcTemplate.update(
                "INSERT INTO notification_outbox "
                        + "(event_id, notification_id, event_type, payload, available_at) "
                        + "VALUES (?, ?, ?, ?::jsonb, " + availableAtExpression + ")",
                event.eventId(),
                event.notificationId(),
                event.eventType(),
                jsonMapper.writeValueAsString(event)
        );
    }
}
