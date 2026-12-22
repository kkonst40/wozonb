package com.example.notification.application;

import com.example.notification.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.gateway.stub.fail-first-attempts=100",
        "app.retry.poll-interval=50ms",
        "app.retry.base-delay=10ms",
        "app.retry.max-delay=20ms",
        "app.retry.max-attempts=2",
        "app.retry.processing-lease=1s",
        "app.outbox.poll-interval=1h"
})
class NotificationDispatchWorkerExhaustedIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void failsNotificationAndEnqueuesFailureEventWhenTransientRetriesAreExhausted() {
        UUID notificationId = insertPendingNotification();

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertEquals(
                        "FAILED",
                        jdbcTemplate.queryForObject(
                                "SELECT status FROM notifications WHERE id = ?",
                                String.class,
                                notificationId
                        )
                )
        );

        assertEquals(
                "NotificationFailed",
                jdbcTemplate.queryForObject(
                        "SELECT payload->>'eventType' FROM notification_outbox WHERE notification_id = ?",
                        String.class,
                        notificationId
                )
        );
        assertEquals(
                "FAILED",
                jdbcTemplate.queryForObject(
                        "SELECT payload->>'status' FROM notification_outbox WHERE notification_id = ?",
                        String.class,
                        notificationId
                )
        );
        assertEquals(
                2,
                jdbcTemplate.queryForObject(
                        "SELECT attempt_count FROM notifications WHERE id = ?",
                        Integer.class,
                        notificationId
                )
        );
    }

    private UUID insertPendingNotification() {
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
                        'customer@example.com', 'Subject', 'Body', 'PENDING', 0,
                        CURRENT_TIMESTAMP - INTERVAL '1 second')
                """,
                notificationId,
                orderId,
                paymentId,
                UUID.randomUUID(),
                sourceEventId,
                "notification:" + sourceEventId
        );
        return notificationId;
    }
}
