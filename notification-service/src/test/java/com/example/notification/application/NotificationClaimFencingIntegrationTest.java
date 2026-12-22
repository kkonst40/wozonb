package com.example.notification.application;

import com.example.notification.TestcontainersConfiguration;
import com.example.notification.domain.NotificationAttempt;
import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationType;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.outbox.poll-interval=1h",
        "app.retry.processing-lease=1s",
        "app.retry.max-attempts=10",
        "app.retry.batch-size=1000"
})
class NotificationClaimFencingIntegrationTest {

    @Autowired
    private NotificationProcessingService notificationProcessingService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void staleAttemptCannotChangeStatusOrEnqueueEvents() {
        NotificationAttempt current = insertNotification("PROCESSING", 2, false);
        NotificationAttempt stale = withAttemptCount(current, 1);

        assertThrows(
                IllegalStateException.class,
                () -> notificationProcessingService.complete(stale, NotificationDeliveryResult.ACCEPTED)
        );
        assertThrows(
                IllegalStateException.class,
                () -> notificationProcessingService.retry(stale, "stale retry")
        );
        assertThrows(
                IllegalStateException.class,
                () -> notificationProcessingService.fail(stale, "stale failure")
        );

        assertEquals("PROCESSING", status(current.notificationId()));
        assertEquals(2, attemptCount(current.notificationId()));
        assertNull(lastError(current.notificationId()));
        assertEquals(0, outboxCount(current.notificationId()));

        notificationProcessingService.complete(current, NotificationDeliveryResult.ACCEPTED);

        assertEquals("ACCEPTED", status(current.notificationId()));
        assertEquals(1, outboxCount(current.notificationId()));
        assertEquals(
                "NotificationAccepted",
                jdbcTemplate.queryForObject(
                        "SELECT event_type FROM notification_outbox WHERE notification_id = ?",
                        String.class,
                        current.notificationId()
                )
        );
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox "
                        + "WHERE notification_id = ? AND event_type = 'NotificationFailed'",
                Integer.class,
                current.notificationId()
        ));
    }

    @Test
    void renewingLeaseKeepsClaimedNotificationFromBeingReclaimed() {
        NotificationAttempt pending = insertNotification("PENDING", 0, false);
        List<NotificationAttempt> claimed = notificationProcessingService.claimDueNotifications();
        NotificationAttempt attempt = find(claimed, pending.notificationId());
        assertEquals(1, attempt.attemptCount());

        jdbcTemplate.update(
                "UPDATE notifications SET processing_started_at = CURRENT_TIMESTAMP - INTERVAL '5 seconds' "
                        + "WHERE id = ?",
                pending.notificationId()
        );

        assertTrue(notificationProcessingService.renewLease(attempt));

        List<NotificationAttempt> secondClaim = notificationProcessingService.claimDueNotifications();
        assertFalse(secondClaim.stream().anyMatch(
                candidate -> candidate.notificationId().equals(pending.notificationId())
        ));
        assertEquals("PROCESSING", status(pending.notificationId()));
        assertEquals(1, attemptCount(pending.notificationId()));
    }

    @Test
    void renewRemainingLeasesRefreshesWholePendingBatch() {
        NotificationAttempt firstPending = insertNotification("PENDING", 0, false);
        NotificationAttempt secondPending = insertNotification("PENDING", 0, false);
        List<NotificationAttempt> claimed = notificationProcessingService.claimDueNotifications();
        NotificationAttempt first = find(claimed, firstPending.notificationId());
        NotificationAttempt second = find(claimed, secondPending.notificationId());

        jdbcTemplate.update(
                "UPDATE notifications SET processing_started_at = CURRENT_TIMESTAMP - INTERVAL '5 seconds' "
                        + "WHERE id IN (?, ?)",
                first.notificationId(),
                second.notificationId()
        );

        assertTrue(notificationProcessingService.renewLease(first));
        notificationProcessingService.renewRemainingLeases(List.of(second));

        List<NotificationAttempt> secondClaim = notificationProcessingService.claimDueNotifications();
        assertFalse(secondClaim.stream().anyMatch(
                candidate -> candidate.notificationId().equals(first.notificationId())
                        || candidate.notificationId().equals(second.notificationId())
        ));
        assertEquals(1, attemptCount(first.notificationId()));
        assertEquals(1, attemptCount(second.notificationId()));
    }

    @Test
    void reclaimedLeasePreventsOldWorkerFromOverwritingNewResult() {
        NotificationAttempt expired = insertNotification("PROCESSING", 1, true);

        List<NotificationAttempt> reclaimedClaims = notificationProcessingService.claimDueNotifications();
        NotificationAttempt reclaimed = find(reclaimedClaims, expired.notificationId());
        assertEquals(2, reclaimed.attemptCount());

        NotificationAttempt oldWorker = withAttemptCount(reclaimed, 1);
        assertThrows(
                IllegalStateException.class,
                () -> notificationProcessingService.retry(oldWorker, "old worker transient error")
        );
        assertThrows(
                IllegalStateException.class,
                () -> notificationProcessingService.complete(
                        oldWorker,
                        NotificationDeliveryResult.ACCEPTED
                )
        );

        assertEquals("PROCESSING", status(expired.notificationId()));
        assertEquals(2, attemptCount(expired.notificationId()));
        assertNull(lastError(expired.notificationId()));
        assertEquals(0, outboxCount(expired.notificationId()));

        notificationProcessingService.complete(reclaimed, NotificationDeliveryResult.ACCEPTED);

        assertEquals("ACCEPTED", status(expired.notificationId()));
        assertEquals(2, attemptCount(expired.notificationId()));
        assertEquals(1, outboxCount(expired.notificationId()));
        assertEquals(
                "NotificationAccepted",
                jdbcTemplate.queryForObject(
                        "SELECT event_type FROM notification_outbox WHERE notification_id = ?",
                        String.class,
                        expired.notificationId()
                )
        );
    }

    @Test
    void oldWorkerCannotFailNotificationAfterAnotherWorkerReclaimedIt() {
        NotificationAttempt expired = insertNotification("PROCESSING", 1, true);

        List<NotificationAttempt> reclaimedClaims = notificationProcessingService.claimDueNotifications();
        NotificationAttempt reclaimed = find(reclaimedClaims, expired.notificationId());
        NotificationAttempt oldWorker = withAttemptCount(reclaimed, 1);

        assertThrows(
                IllegalStateException.class,
                () -> notificationProcessingService.fail(oldWorker, "old worker permanent error")
        );

        assertEquals("PROCESSING", status(expired.notificationId()));
        assertEquals(2, attemptCount(expired.notificationId()));
        assertNull(lastError(expired.notificationId()));
        assertEquals(0, outboxCount(expired.notificationId()));
    }

    private NotificationAttempt find(List<NotificationAttempt> attempts, UUID notificationId) {
        return attempts.stream()
                .filter(candidate -> candidate.notificationId().equals(notificationId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected claim for " + notificationId));
    }

    private NotificationAttempt withAttemptCount(NotificationAttempt attempt, int attemptCount) {
        return new NotificationAttempt(
                attempt.notificationId(),
                attempt.orderId(),
                attempt.customerId(),
                attempt.channel(),
                attempt.type(),
                attempt.recipient(),
                attempt.subject(),
                attempt.body(),
                attemptCount,
                attempt.lastError()
        );
    }

    private NotificationAttempt insertNotification(String status, int attemptCount, boolean expiredLease) {
        UUID notificationId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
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
                        'customer@example.com', 'Subject', 'Body', ?, ?,
                        CURRENT_TIMESTAMP - INTERVAL '1 hour',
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
                "notification:" + sourceEventId,
                status,
                attemptCount,
                status,
                expiredLease
        );

        return new NotificationAttempt(
                notificationId,
                orderId,
                customerId,
                NotificationChannel.EMAIL,
                NotificationType.PAYMENT_SUCCEEDED,
                "customer@example.com",
                "Subject",
                "Body",
                attemptCount,
                null
        );
    }

    private String status(UUID notificationId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM notifications WHERE id = ?",
                String.class,
                notificationId
        );
    }

    private int attemptCount(UUID notificationId) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT attempt_count FROM notifications WHERE id = ?",
                Integer.class,
                notificationId
        );
        return value == null ? 0 : value;
    }

    private String lastError(UUID notificationId) {
        return jdbcTemplate.queryForObject(
                "SELECT last_error FROM notifications WHERE id = ?",
                String.class,
                notificationId
        );
    }

    private int outboxCount(UUID notificationId) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox WHERE notification_id = ?",
                Integer.class,
                notificationId
        );
        return value == null ? 0 : value;
    }
}
