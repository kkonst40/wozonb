package com.example.notification.application;

import com.example.notification.domain.NotificationAttempt;
import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationType;
import com.example.notification.messaging.contract.NotificationEvent;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class NotificationEventFactoryTest {

    private final NotificationEventFactory factory = new NotificationEventFactory();
    private final NotificationAttempt attempt = attempt();

    @Test
    void createsAcceptedEvent() {
        NotificationEvent event = factory.accepted(attempt);

        assertNotNull(event.eventId());
        assertEquals(NotificationEvent.EVENT_TYPE_ACCEPTED, event.eventType());
        assertEquals(attempt.notificationId(), event.notificationId());
        assertEquals(attempt.orderId(), event.orderId());
        assertEquals(attempt.customerId(), event.customerId());
        assertEquals("ORDER_CREATED", event.type());
        assertEquals("EMAIL", event.channel());
        assertEquals(attempt.recipient(), event.recipient());
        assertEquals("ACCEPTED", event.status());
        assertNull(event.failureReason());
        assertNotNull(event.occurredAt());
    }

    @Test
    void createsSentEvent() {
        NotificationEvent event = factory.sent(attempt);

        assertEquals(NotificationEvent.EVENT_TYPE_SENT, event.eventType());
        assertEquals("SENT", event.status());
        assertNull(event.failureReason());
    }

    @Test
    void createsFailedEventWithReason() {
        NotificationEvent event = factory.failed(attempt, "provider rejected");

        assertEquals(NotificationEvent.EVENT_TYPE_FAILED, event.eventType());
        assertEquals("FAILED", event.status());
        assertEquals("provider rejected", event.failureReason());
    }

    @Test
    void generatesUniqueEventIds() {
        assertNotEquals(factory.accepted(attempt).eventId(), factory.accepted(attempt).eventId());
    }

    private NotificationAttempt attempt() {
        return new NotificationAttempt(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                NotificationChannel.EMAIL,
                NotificationType.ORDER_CREATED,
                "customer@example.com",
                "Order received",
                "Hello",
                1,
                null
        );
    }
}
