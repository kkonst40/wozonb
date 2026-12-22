package com.example.notification.application;

import com.example.notification.TestcontainersConfiguration;
import com.example.notification.domain.NotificationAttempt;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.outbox.poll-interval=1h",
        "app.retry.processing-lease=1s",
        "app.retry.max-attempts=10"
})
class NotificationLeaseReclaimIntegrationTest {

    @Autowired
    private NotificationProcessingService notificationProcessingService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void reclaimsExpiredProcessingLeaseBelowAttemptLimit() {
        UUID notificationId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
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
                    channel, type, recipient, subject, body, status, attempt_count,
                    next_attempt_at, processing_started_at
                )
                VALUES (?, ?, ?, ?, ?, ?, 'EMAIL', 'PAYMENT_SUCCEEDED',
                        'customer@example.com', 'Subject', 'Body', 'PROCESSING', 1,
                        CURRENT_TIMESTAMP - INTERVAL '1 hour',
                        CURRENT_TIMESTAMP - INTERVAL '5 seconds')
                """,
                notificationId,
                orderId,
                paymentId,
                UUID.randomUUID(),
                sourceEventId,
                "notification:" + sourceEventId
        );

        List<NotificationAttempt> claimed = notificationProcessingService.claimDueNotifications();

        assertTrue(claimed.stream().anyMatch(
                candidate -> candidate.notificationId().equals(notificationId)
        ));
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM notifications WHERE id = ?",
                String.class,
                notificationId
        ));
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT attempt_count FROM notifications WHERE id = ?",
                Integer.class,
                notificationId
        ));
    }
}
