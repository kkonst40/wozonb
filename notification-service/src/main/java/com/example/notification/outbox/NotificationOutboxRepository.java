package com.example.notification.outbox;

import com.example.notification.messaging.contract.NotificationEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Repository
public class NotificationOutboxRepository {

    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;

    public NotificationOutboxRepository(JdbcTemplate jdbcTemplate, JsonMapper jsonMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonMapper = jsonMapper;
    }

    public void enqueue(NotificationEvent event) {
        String payload;
        try {
            payload = jsonMapper.writeValueAsString(event);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not serialize notification event", exception);
        }
        jdbcTemplate.update("""
                INSERT INTO notification_outbox (event_id, notification_id, event_type, payload)
                VALUES (?, ?, ?, ?::jsonb)
                ON CONFLICT (notification_id, event_type) DO NOTHING
                """,
                event.eventId(),
                event.notificationId(),
                event.eventType(),
                payload
        );
    }

    public List<OutboxMessage> claimBatch(Duration claimLease, int batchSize) {
        return jdbcTemplate.query("""
                WITH candidates AS (
                    SELECT event_id
                    FROM notification_outbox
                    WHERE published_at IS NULL
                      AND available_at <= CURRENT_TIMESTAMP
                      AND (claimed_at IS NULL
                           OR claimed_at <= CURRENT_TIMESTAMP - (? * INTERVAL '1 millisecond'))
                    ORDER BY available_at, created_at
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED
                )
                UPDATE notification_outbox AS event
                SET claimed_at = CURRENT_TIMESTAMP,
                    claim_token = ?,
                    attempts = event.attempts + 1
                FROM candidates
                WHERE event.event_id = candidates.event_id
                RETURNING event.event_id, event.notification_id, event.payload->>'orderId' AS order_id,
                          event.event_type, event.payload::text AS payload, event.attempts, event.claim_token
                """,
                this::mapOutboxMessage,
                claimLease.toMillis(),
                batchSize,
                UUID.randomUUID()
        );
    }

    public void markPublished(OutboxMessage message) {
        jdbcTemplate.update("""
                UPDATE notification_outbox
                SET published_at = CURRENT_TIMESTAMP, claimed_at = NULL, claim_token = NULL, last_error = NULL
                WHERE event_id = ? AND claim_token = ? AND published_at IS NULL
                """,
                message.eventId(),
                message.claimToken()
        );
    }

    public int releaseForRetry(OutboxMessage message, Duration retryDelay, String error) {
        return jdbcTemplate.update("""
                UPDATE notification_outbox
                SET available_at = CURRENT_TIMESTAMP + (? * INTERVAL '1 millisecond'),
                    claimed_at = NULL, claim_token = NULL, last_error = ?
                WHERE event_id = ? AND claim_token = ? AND published_at IS NULL
                """,
                retryDelay.toMillis(),
                error,
                message.eventId(),
                message.claimToken()
        );
    }

    public long countPending() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox WHERE published_at IS NULL",
                Long.class
        );
        return count == null ? 0L : count;
    }

    private OutboxMessage mapOutboxMessage(ResultSet resultSet, int rowNumber) throws SQLException {
        return new OutboxMessage(
                resultSet.getObject("event_id", UUID.class),
                resultSet.getObject("notification_id", UUID.class),
                UUID.fromString(resultSet.getString("order_id")),
                resultSet.getString("event_type"),
                resultSet.getString("payload"),
                resultSet.getInt("attempts"),
                resultSet.getObject("claim_token", UUID.class)
        );
    }
}
