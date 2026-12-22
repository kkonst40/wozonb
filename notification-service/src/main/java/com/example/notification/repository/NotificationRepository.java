package com.example.notification.repository;

import com.example.notification.domain.Notification;
import com.example.notification.domain.NotificationAttempt;
import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationStatus;
import com.example.notification.domain.NotificationType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class NotificationRepository {

    private static final String NOTIFICATION_COLUMNS = """
            id, order_id, payment_id, customer_id, channel, type, recipient, subject, body,
            status, attempt_count, last_error, created_at, accepted_at, sent_at, read_at
            """;

    private final JdbcTemplate jdbcTemplate;

    public NotificationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void create(
            UUID notificationId,
            UUID orderId,
            UUID paymentId,
            UUID customerId,
            UUID sourceEventId,
            String idempotencyKey,
            NotificationChannel channel,
            NotificationType type,
            String recipient,
            String subject,
            String body
    ) {
        jdbcTemplate.update("""
                INSERT INTO notifications (
                    id, order_id, payment_id, customer_id, source_event_id, idempotency_key,
                    channel, type, recipient, subject, body, status
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                notificationId,
                orderId,
                paymentId,
                customerId,
                sourceEventId,
                idempotencyKey,
                channel.name(),
                type.name(),
                recipient,
                subject,
                body,
                NotificationStatus.PENDING.name()
        );
    }

    public List<NotificationAttempt> failExpiredProcessing(int maxAttempts, Duration processingLease) {
        return jdbcTemplate.query("""
                UPDATE notifications
                SET status = ?,
                    processing_started_at = NULL,
                    last_error = COALESCE(last_error, 'Processing lease expired after maximum attempts')
                WHERE status = ?
                  AND attempt_count >= ?
                  AND processing_started_at <= CURRENT_TIMESTAMP - (? * INTERVAL '1 millisecond')
                RETURNING id, order_id, customer_id, channel, type, recipient, subject, body,
                          attempt_count, last_error
                """,
                this::mapNotificationAttempt,
                NotificationStatus.FAILED.name(),
                NotificationStatus.PROCESSING.name(),
                maxAttempts,
                processingLease.toMillis()
        );
    }

    public List<NotificationAttempt> claimDueNotifications(
            int maxAttempts,
            Duration processingLease,
            int batchSize
    ) {
        return jdbcTemplate.query("""
                WITH candidates AS (
                    SELECT id
                    FROM notifications
                    WHERE (status = ? AND next_attempt_at <= CURRENT_TIMESTAMP)
                       OR (status = ?
                           AND processing_started_at <= CURRENT_TIMESTAMP - (? * INTERVAL '1 millisecond')
                           AND attempt_count < ?)
                    ORDER BY next_attempt_at, created_at
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED
                )
                UPDATE notifications AS notification
                SET status = ?,
                    attempt_count = notification.attempt_count + 1,
                    processing_started_at = CURRENT_TIMESTAMP
                FROM candidates
                WHERE notification.id = candidates.id
                RETURNING notification.id, notification.order_id, notification.customer_id,
                          notification.channel, notification.type, notification.recipient,
                          notification.subject, notification.body, notification.attempt_count,
                          notification.last_error
                """,
                this::mapNotificationAttempt,
                NotificationStatus.PENDING.name(),
                NotificationStatus.PROCESSING.name(),
                processingLease.toMillis(),
                maxAttempts,
                batchSize,
                NotificationStatus.PROCESSING.name()
        );
    }

    public int markSent(UUID notificationId, int attemptCount) {
        return jdbcTemplate.update("""
                UPDATE notifications
                SET status = ?, sent_at = CURRENT_TIMESTAMP, processing_started_at = NULL, last_error = NULL
                WHERE id = ? AND status = ? AND attempt_count = ?
                """,
                NotificationStatus.SENT.name(),
                notificationId,
                NotificationStatus.PROCESSING.name(),
                attemptCount
        );
    }

    public int markAccepted(UUID notificationId, int attemptCount) {
        return jdbcTemplate.update("""
                UPDATE notifications
                SET status = ?, accepted_at = CURRENT_TIMESTAMP,
                    processing_started_at = NULL, last_error = NULL
                WHERE id = ? AND status = ? AND attempt_count = ?
                """,
                NotificationStatus.ACCEPTED.name(),
                notificationId,
                NotificationStatus.PROCESSING.name(),
                attemptCount
        );
    }

    public int scheduleRetry(
            UUID notificationId,
            int attemptCount,
            NotificationStatus status,
            Instant nextAttemptAt,
            String error
    ) {
        return jdbcTemplate.update("""
                UPDATE notifications
                SET status = ?, next_attempt_at = ?, processing_started_at = NULL, last_error = ?
                WHERE id = ? AND status = ? AND attempt_count = ?
                """,
                status.name(),
                Timestamp.from(nextAttemptAt),
                error,
                notificationId,
                NotificationStatus.PROCESSING.name(),
                attemptCount
        );
    }

    public int markFailed(UUID notificationId, int attemptCount, String error) {
        return jdbcTemplate.update("""
                UPDATE notifications
                SET status = ?, last_error = ?, processing_started_at = NULL
                WHERE id = ? AND status = ? AND attempt_count = ?
                """,
                NotificationStatus.FAILED.name(),
                error,
                notificationId,
                NotificationStatus.PROCESSING.name(),
                attemptCount
        );
    }

    public int renewLease(UUID notificationId, int attemptCount) {
        return jdbcTemplate.update("""
                UPDATE notifications
                SET processing_started_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = ? AND attempt_count = ?
                """,
                notificationId,
                NotificationStatus.PROCESSING.name(),
                attemptCount
        );
    }

    public void renewLeases(List<NotificationAttempt> attempts) {
        if (attempts.isEmpty()) {
            return;
        }
        List<Object[]> args = attempts.stream()
                .map(attempt -> new Object[]{
                        attempt.notificationId(),
                        NotificationStatus.PROCESSING.name(),
                        attempt.attemptCount()
                })
                .toList();
        jdbcTemplate.batchUpdate("""
                UPDATE notifications
                SET processing_started_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = ? AND attempt_count = ?
                """, args);
    }

    public Optional<Notification> findById(UUID notificationId) {
        return jdbcTemplate.query(
                        "SELECT " + NOTIFICATION_COLUMNS + " FROM notifications WHERE id = ?",
                        this::mapNotification,
                        notificationId
                )
                .stream()
                .findFirst();
    }

    public List<Notification> findPage(
            UUID customerId,
            UUID orderId,
            NotificationType type,
            NotificationStatus status,
            Boolean unread,
            int limit,
            long offset
    ) {
        List<Object> args = new ArrayList<>();
        String where = filter(customerId, orderId, type, status, unread, args);
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(
                "SELECT " + NOTIFICATION_COLUMNS + " FROM notifications" + where
                        + " ORDER BY created_at DESC, id ASC LIMIT ? OFFSET ?",
                this::mapNotification,
                args.toArray()
        );
    }

    public long count(
            UUID customerId,
            UUID orderId,
            NotificationType type,
            NotificationStatus status,
            Boolean unread
    ) {
        List<Object> args = new ArrayList<>();
        String where = filter(customerId, orderId, type, status, unread, args);
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications" + where,
                Long.class,
                args.toArray()
        );
        return count == null ? 0L : count;
    }

    public int markRead(UUID notificationId, UUID customerId) {
        return jdbcTemplate.update("""
                UPDATE notifications
                SET read_at = COALESCE(read_at, CURRENT_TIMESTAMP)
                WHERE id = ? AND customer_id = ?
                """, notificationId, customerId);
    }

    public int markAllRead(UUID customerId) {
        return jdbcTemplate.update("""
                UPDATE notifications
                SET read_at = CURRENT_TIMESTAMP
                WHERE customer_id = ? AND read_at IS NULL
                """, customerId);
    }

    private String filter(
            UUID customerId,
            UUID orderId,
            NotificationType type,
            NotificationStatus status,
            Boolean unread,
            List<Object> args
    ) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (customerId != null) {
            where.append(" AND customer_id = ?");
            args.add(customerId);
        }
        if (orderId != null) {
            where.append(" AND order_id = ?");
            args.add(orderId);
        }
        if (type != null) {
            where.append(" AND type = ?");
            args.add(type.name());
        }
        if (status != null) {
            where.append(" AND status = ?");
            args.add(status.name());
        }
        if (unread != null) {
            where.append(unread ? " AND read_at IS NULL" : " AND read_at IS NOT NULL");
        }
        return where.toString();
    }

    private Notification mapNotification(ResultSet resultSet, int rowNumber) throws SQLException {
        Timestamp acceptedAt = resultSet.getTimestamp("accepted_at");
        Timestamp sentAt = resultSet.getTimestamp("sent_at");
        Timestamp readAt = resultSet.getTimestamp("read_at");
        return new Notification(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("order_id", UUID.class),
                resultSet.getObject("payment_id", UUID.class),
                resultSet.getObject("customer_id", UUID.class),
                NotificationChannel.valueOf(resultSet.getString("channel")),
                NotificationType.valueOf(resultSet.getString("type")),
                resultSet.getString("recipient"),
                resultSet.getString("subject"),
                resultSet.getString("body"),
                NotificationStatus.valueOf(resultSet.getString("status")),
                resultSet.getInt("attempt_count"),
                resultSet.getString("last_error"),
                resultSet.getTimestamp("created_at").toInstant(),
                acceptedAt == null ? null : acceptedAt.toInstant(),
                sentAt == null ? null : sentAt.toInstant(),
                readAt == null ? null : readAt.toInstant()
        );
    }

    private NotificationAttempt mapNotificationAttempt(ResultSet resultSet, int rowNumber)
            throws SQLException {
        return new NotificationAttempt(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("order_id", UUID.class),
                resultSet.getObject("customer_id", UUID.class),
                NotificationChannel.valueOf(resultSet.getString("channel")),
                NotificationType.valueOf(resultSet.getString("type")),
                resultSet.getString("recipient"),
                resultSet.getString("subject"),
                resultSet.getString("body"),
                resultSet.getInt("attempt_count"),
                resultSet.getString("last_error")
        );
    }
}
