package com.example.notification.application;

import com.example.notification.TestcontainersConfiguration;
import com.example.notification.messaging.NotificationEventFixtures;
import com.example.notification.messaging.contract.OrderEvent;
import com.example.notification.outbox.NotificationOutboxRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.outbox.poll-interval=1h"
})
class NotificationMetricsIntegrationTest {

    @Autowired
    private OrderCreatedHandler orderCreatedHandler;

    @Autowired
    private NotificationOutboxRepository outboxRepository;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void duplicateOrderEventIncrementsDuplicatesAndCreationMetrics() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(
                eventId,
                orderId,
                UUID.randomUUID()
        );
        OrderEvent event = jsonMapper.readValue(message, OrderEvent.class);

        double createdBefore = counter("notifications.created", "type", "ORDER_CREATED");
        double duplicatesBefore = counter("notifications.inbox.duplicates");

        orderCreatedHandler.handle(event, message);
        orderCreatedHandler.handle(event, message);

        assertEquals(createdBefore + 1.0, counter("notifications.created", "type", "ORDER_CREATED"));
        assertEquals(duplicatesBefore + 1.0, counter("notifications.inbox.duplicates"));
    }

    @Test
    void pendingOutboxGaugeIsRegisteredAndTracksRepositoryCount() {
        assertNotNull(meterRegistry.find("notifications.outbox.pending").gauge());
        assertEquals(
                (double) outboxRepository.countPending(),
                meterRegistry.get("notifications.outbox.pending").gauge().value()
        );
    }

    private double counter(String name, String... tags) {
        Counter counter = meterRegistry.find(name).tags(tags).counter();
        return counter == null ? 0.0 : counter.count();
    }
}
