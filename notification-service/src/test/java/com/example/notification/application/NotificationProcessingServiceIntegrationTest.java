package com.example.notification.application;

import com.example.notification.TestcontainersConfiguration;
import com.example.notification.domain.NotificationAttempt;
import com.example.notification.gateway.NotificationDeliveryResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.outbox.poll-interval=1h",
        "app.retry.base-delay=1s",
        "app.retry.max-delay=5s"
})
class NotificationProcessingServiceIntegrationTest {

    @Autowired
    private NotificationProcessingService notificationProcessingService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void marksNotificationAcceptedAndEnqueuesAcceptedEvent() {
        NotificationAttempt attempt = insertNotification("PROCESSING", 1, false);

        notificationProcessingService.complete(attempt, NotificationDeliveryResult.ACCEPTED);

        assertEquals(
                "ACCEPTED",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM notifications WHERE id = ?",
                        String.class,
                        attempt.notificationId()
                )
        );
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT accepted_at FROM notifications WHERE id = ?",
                java.sql.Timestamp.class,
                attempt.notificationId()
        ));
        assertEquals(
                "NotificationAccepted",
                outboxValue(attempt.notificationId(), "eventType", "NotificationAccepted")
        );
        assertEquals("ACCEPTED", outboxValue(attempt.notificationId(), "status", "NotificationAccepted"));
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notification_outbox WHERE notification_id = ? AND event_type = 'NotificationSent'",
                        Integer.class,
                        attempt.notificationId()
                )
        );
    }

    @Test
    void marksNotificationSentOnlyWhenGatewayReportsDelivery() {
        NotificationAttempt attempt = insertNotification("PROCESSING", 1, false);

        notificationProcessingService.complete(attempt, NotificationDeliveryResult.DELIVERED);

        assertEquals(
                "SENT",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM notifications WHERE id = ?",
                        String.class,
                        attempt.notificationId()
                )
        );
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT sent_at FROM notifications WHERE id = ?",
                java.sql.Timestamp.class,
                attempt.notificationId()
        ));
        assertEquals(
                "NotificationSent",
                outboxValue(attempt.notificationId(), "eventType", "NotificationSent")
        );
    }

    @Test
    void schedulesRetryWithoutOutboxUntilAttemptsAreExhausted() {
        NotificationAttempt attempt = insertNotification("PROCESSING", 1, false);

        boolean exhausted = notificationProcessingService.retry(attempt, "Gateway unavailable");

        assertFalse(exhausted);
        assertEquals(
                "PENDING",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM notifications WHERE id = ?",
                        String.class,
                        attempt.notificationId()
                )
        );
        assertTrue(jdbcTemplate.queryForObject(
                "SELECT next_attempt_at > CURRENT_TIMESTAMP FROM notifications WHERE id = ?",
                Boolean.class,
                attempt.notificationId()
        ));
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notification_outbox WHERE notification_id = ?",
                        Integer.class,
                        attempt.notificationId()
                )
        );

        NotificationAttempt exhaustedAttempt = insertNotification("PROCESSING", 10, false);

        assertTrue(notificationProcessingService.retry(exhaustedAttempt, "Gateway unavailable"));

        assertEquals(
                "FAILED",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM notifications WHERE id = ?",
                        String.class,
                        exhaustedAttempt.notificationId()
                )
        );
        assertEquals(
                "NotificationFailed",
                outboxValue(exhaustedAttempt.notificationId(), "eventType")
        );
        assertEquals(
                "Gateway unavailable",
                outboxValue(exhaustedAttempt.notificationId(), "failureReason")
        );
    }

    @Test
    void marksNotificationFailedOnPermanentError() {
        NotificationAttempt attempt = insertNotification("PROCESSING", 1, false);

        notificationProcessingService.fail(attempt, "Invalid recipient");

        assertEquals(
                "FAILED",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM notifications WHERE id = ?",
                        String.class,
                        attempt.notificationId()
                )
        );
        assertEquals("NotificationFailed", outboxValue(attempt.notificationId(), "eventType"));
        assertEquals(
                "Invalid recipient",
                outboxValue(attempt.notificationId(), "failureReason")
        );
    }

    @Test
    void claimsPendingNotificationsAndMarksThemProcessing() {
        NotificationAttempt attempt = insertNotification("PENDING", 0, false);

        List<NotificationAttempt> claimed = notificationProcessingService.claimDueNotifications();

        assertTrue(claimed.stream().anyMatch(
                candidate -> candidate.notificationId().equals(attempt.notificationId())
        ));
        assertEquals(
                "PROCESSING",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM notifications WHERE id = ?",
                        String.class,
                        attempt.notificationId()
                )
        );
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT attempt_count FROM notifications WHERE id = ?",
                        Integer.class,
                        attempt.notificationId()
                )
        );
    }

    @Test
    void failsNotificationWithExpiredProcessingLeaseAndEnqueuesFailureEvent() {
        NotificationAttempt attempt = insertNotification("PROCESSING", 10, true);

        notificationProcessingService.claimDueNotifications();

        assertEquals(
                "FAILED",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM notifications WHERE id = ?",
                        String.class,
                        attempt.notificationId()
                )
        );
        assertEquals("NotificationFailed", outboxValue(attempt.notificationId(), "eventType"));
        assertEquals(
                "Processing lease expired after maximum attempts",
                outboxValue(attempt.notificationId(), "failureReason")
        );
    }

    private NotificationAttempt insertNotification(
            String status,
            int attemptCount,
            boolean expiredLease
    ) {
        UUID notificationId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();
        String idempotencyKey = "notification:" + sourceEventId;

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
                    channel, type, recipient, subject, body, status, attempt_count,
                    next_attempt_at, processing_started_at
                )
                VALUES (?, ?, ?, ?, ?, ?, 'EMAIL', 'PAYMENT_SUCCEEDED',
                        'customer@example.com', 'Subject', 'Body', ?, ?,
                        CURRENT_TIMESTAMP - INTERVAL '1 second',
                        CASE
                            WHEN ? = 'PROCESSING' THEN
                                CASE WHEN ? THEN CURRENT_TIMESTAMP - INTERVAL '5 seconds'
                                     ELSE CURRENT_TIMESTAMP END
                            ELSE NULL
                        END)
                """,
                notificationId,
                orderId,
                paymentId,
                customerId,
                sourceEventId,
                idempotencyKey,
                status,
                attemptCount,
                status,
                expiredLease
        );

        return new NotificationAttempt(
                notificationId,
                orderId,
                customerId,
                com.example.notification.domain.NotificationChannel.EMAIL,
                com.example.notification.domain.NotificationType.PAYMENT_SUCCEEDED,
                "customer@example.com",
                "Subject",
                "Body",
                attemptCount,
                null
        );
    }

    private String outboxValue(UUID notificationId, String field, String eventType) {
        return jdbcTemplate.queryForObject(
                "SELECT payload->>? FROM notification_outbox WHERE notification_id = ? AND event_type = ?",
                String.class,
                field,
                notificationId,
                eventType
        );
    }

    private String outboxValue(UUID notificationId, String field) {
        return jdbcTemplate.queryForObject(
                "SELECT payload->>? FROM notification_outbox WHERE notification_id = ? "
                        + "ORDER BY created_at DESC LIMIT 1",
                String.class,
                field,
                notificationId
        );
    }
}
