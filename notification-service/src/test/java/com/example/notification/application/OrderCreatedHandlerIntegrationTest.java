package com.example.notification.application;

import com.example.notification.TestcontainersConfiguration;
import com.example.notification.messaging.NotificationEventFixtures;
import com.example.notification.messaging.contract.OrderEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.outbox.poll-interval=1h"
})
class OrderCreatedHandlerIntegrationTest {

    @Autowired
    private OrderCreatedHandler orderCreatedHandler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void processesOrderCreatedEventExactlyOnce() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(eventId, orderId, customerId);
        OrderEvent event = jsonMapper.readValue(message, OrderEvent.class);

        orderCreatedHandler.handle(event, message);
        orderCreatedHandler.handle(event, message);

        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM inbox_events WHERE event_id = ?",
                        Integer.class,
                        eventId
                )
        );
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM order_recipients WHERE order_id = ?",
                        Integer.class,
                        orderId
                )
        );
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notifications WHERE source_event_id = ?",
                        Integer.class,
                        eventId
                )
        );
        assertEquals(
                "ORDER_CREATED",
                jdbcTemplate.queryForObject(
                        "SELECT type FROM notifications WHERE source_event_id = ?",
                        String.class,
                        eventId
                )
        );
        assertTrue(
                jdbcTemplate.queryForObject(
                        "SELECT recipient FROM notifications WHERE source_event_id = ?",
                        String.class,
                        eventId
                ).contains(customerId.toString())
        );
    }

    @Test
    void rejectsInvalidPayloadBeforeWritingToInbox() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(
                        eventId,
                        orderId,
                        UUID.randomUUID()
                )
                .replace("\"currency\": \"USD\"", "\"currency\": \"usd\"");
        OrderEvent event = jsonMapper.readValue(message, OrderEvent.class);

        assertThrows(IllegalArgumentException.class, () -> orderCreatedHandler.handle(event, message));

        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM inbox_events WHERE event_id = ?",
                        Integer.class,
                        eventId
                )
        );
    }

    @Test
    void rollsBackInboxAndRecipientWhenNotificationCannotBeCreated() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(eventId, orderId, customerId);
        OrderEvent event = jsonMapper.readValue(message, OrderEvent.class);

        UUID conflictingSourceEvent = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO inbox_events (event_id, event_type, aggregate_type, aggregate_id, payload)
                VALUES (?, 'OrderCreated', 'Order', ?, '{}'::jsonb)
                """,
                conflictingSourceEvent,
                UUID.randomUUID()
        );
        jdbcTemplate.update("""
                INSERT INTO notifications (
                    id, order_id, payment_id, customer_id, source_event_id, idempotency_key,
                    channel, type, recipient, subject, body, status
                )
                VALUES (?, ?, NULL, ?, ?, ?, 'EMAIL', 'ORDER_CREATED',
                        'other@example.com', 'Subject', 'Body', 'PENDING')
                """,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                conflictingSourceEvent,
                "notification:" + eventId
        );

        assertThrows(RuntimeException.class, () -> orderCreatedHandler.handle(event, message));

        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM inbox_events WHERE event_id = ?",
                Integer.class,
                eventId
        ));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_recipients WHERE order_id = ?",
                Integer.class,
                orderId
        ));
    }
}
