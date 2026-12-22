package com.example.order.outbox;

import com.example.order.TestcontainersConfiguration;
import com.example.order.application.CreateOrderCommand;
import com.example.order.application.CreateOrderItemCommand;
import com.example.order.application.OrderResult;
import com.example.order.application.OrderService;
import com.example.order.catalog.StubProductCatalog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, OutboxPublisherFailureIntegrationTest.FailingKafkaConfiguration.class})
@SpringBootTest(properties = {
        "app.outbox.poll-interval=1h",
        "app.outbox.dead-letter-after-attempts=2",
        "app.outbox.retry-base-delay=1s",
        "app.outbox.retry-max-delay=5s"
})
class OutboxPublisherFailureIntegrationTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private OutboxPublisher outboxPublisher;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void failEverySend() {
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka down")));
    }

    @Test
    void recordsFailureForOneEventAndMovesEventAtAttemptLimitToDeadLetter() {
        OrderResult retriedOrder = createOrder();
        OrderResult deadLetteredOrder = createOrder();
        jdbcTemplate.update(
                "UPDATE outbox_events SET attempts = 1 WHERE aggregate_id = ?",
                deadLetteredOrder.id()
        );

        outboxPublisher.publishPendingEvents();

        UUID retriedEventId = eventId(retriedOrder.id());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT attempts FROM outbox_events WHERE id = ?",
                Integer.class,
                retriedEventId
        ));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT published_at FROM outbox_events WHERE id = ?",
                Instant.class,
                retriedEventId
        ));
        assertTrue(jdbcTemplate.queryForObject(
                "SELECT last_error FROM outbox_events WHERE id = ?",
                String.class,
                retriedEventId
        ).contains("kafka down"));

        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ?",
                Integer.class,
                deadLetteredOrder.id()
        ));
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT attempts FROM outbox_dead_letter WHERE aggregate_id = ?",
                Integer.class,
                deadLetteredOrder.id()
        ));
        assertTrue(jdbcTemplate.queryForObject(
                "SELECT last_error FROM outbox_dead_letter WHERE aggregate_id = ?",
                String.class,
                deadLetteredOrder.id()
        ).contains("kafka down"));
    }

    @Test
    void deadLetteredEventRetainsOriginalPayloadAndMetadata() {
        OrderResult order = createOrder();
        jdbcTemplate.update(
                "UPDATE outbox_events SET attempts = 1 WHERE aggregate_id = ?",
                order.id()
        );

        outboxPublisher.publishPendingEvents();

        assertEquals("Order", jdbcTemplate.queryForObject(
                "SELECT aggregate_type FROM outbox_dead_letter WHERE aggregate_id = ?",
                String.class,
                order.id()
        ));
        assertEquals("OrderCreated", jdbcTemplate.queryForObject(
                "SELECT event_type FROM outbox_dead_letter WHERE aggregate_id = ?",
                String.class,
                order.id()
        ));
        assertEquals(order.id().toString(), jdbcTemplate.queryForObject(
                "SELECT payload->>'aggregateId' FROM outbox_dead_letter WHERE aggregate_id = ?",
                String.class,
                order.id()
        ));
    }

    private OrderResult createOrder() {
        return orderService.createOrder(new CreateOrderCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "USD",
                List.of(new CreateOrderItemCommand(StubProductCatalog.COFFEE_ID, 1))
        ), UUID.randomUUID().toString()).order();
    }

    private UUID eventId(UUID orderId) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM outbox_events WHERE aggregate_id = ?",
                UUID.class,
                orderId
        );
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FailingKafkaConfiguration {

        @Bean
        @Primary
        KafkaTemplate<String, String> failingKafkaTemplate() {
            return mock(KafkaTemplate.class);
        }
    }
}
