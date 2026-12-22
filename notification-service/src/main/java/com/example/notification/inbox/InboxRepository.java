package com.example.notification.inbox;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class InboxRepository {

    private final JdbcTemplate jdbcTemplate;

    public InboxRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Inserts the event unless it has already been consumed.
     *
     * @return {@code true} when the event was new and got inserted
     */
    public boolean tryInsert(InboxEvent event) {
        int inserted = jdbcTemplate.update("""
                INSERT INTO inbox_events (event_id, event_type, aggregate_type, aggregate_id, payload)
                VALUES (?, ?, ?, ?, ?::jsonb)
                ON CONFLICT (event_id) DO NOTHING
                """,
                event.eventId(),
                event.eventType(),
                event.aggregateType(),
                event.aggregateId(),
                event.payload()
        );
        return inserted == 1;
    }
}
