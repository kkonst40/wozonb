package com.example.order.outbox;

import com.example.order.TestcontainersConfiguration;
import com.example.order.application.CreateOrderCommand;
import com.example.order.application.CreateOrderItemCommand;
import com.example.order.application.OrderResult;
import com.example.order.application.OrderService;
import com.example.order.catalog.StubProductCatalog;
import com.example.order.messaging.contract.OrderCreatedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "app.outbox.poll-interval=1h")
class OutboxPublisherIntegrationTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private OutboxPublisher outboxPublisher;

    @Autowired
    private OutboxDeadLetterService outboxDeadLetterService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void movesUnpublishedEventToDeadLetter() {
        OrderResult order = orderService.createOrder(new CreateOrderCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "USD",
                List.of(new CreateOrderItemCommand(StubProductCatalog.COFFEE_ID, 1))
        ), UUID.randomUUID().toString()).order();

        jdbcTemplate.update(
                "UPDATE outbox_events SET next_attempt_at = CURRENT_TIMESTAMP + INTERVAL '1 day' "
                        + "WHERE aggregate_id = ?",
                order.id()
        );
        UUID eventId = jdbcTemplate.queryForObject(
                "SELECT id FROM outbox_events WHERE aggregate_id = ?",
                UUID.class,
                order.id()
        );

        assertTrue(outboxDeadLetterService.move(eventId, null, "test failure"));

        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_dead_letter WHERE id = ?",
                Integer.class,
                eventId
        ));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE id = ?",
                Integer.class,
                eventId
        ));
    }

    @Test
    void sendsStoredJsonToKafkaAndMarksEventPublished() {
        OrderResult order = orderService.createOrder(new CreateOrderCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "USD",
                List.of(new CreateOrderItemCommand(StubProductCatalog.COFFEE_ID, 1))
        ), UUID.randomUUID().toString()).order();

        outboxPublisher.publishPendingEvents();

        assertNotNull(
                jdbcTemplate.queryForObject(
                        "SELECT published_at FROM outbox_events WHERE aggregate_id = ?",
                        java.time.Instant.class,
                        order.id()
                )
        );
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ? AND published_at IS NOT NULL",
                        Integer.class,
                        order.id()
                )
        );
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ? "
                                + "AND (claim_token IS NOT NULL OR claimed_at IS NOT NULL)",
                        Integer.class,
                        order.id()
                )
        );

        String storedPayload = jdbcTemplate.queryForObject(
                "SELECT payload::text FROM outbox_events WHERE aggregate_id = ?",
                String.class,
                order.id()
        );
        OrderCreatedEvent event = jsonMapper.readValue(storedPayload, OrderCreatedEvent.class);
        assertEquals(order.id(), event.aggregateId());
        assertEquals(order.id(), event.payload().id());
    }

}
