package com.example.notification.gateway;

import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationType;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StubNotificationGatewayTest {

    private final NotificationMessage message = new NotificationMessage(
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            NotificationChannel.EMAIL,
            NotificationType.ORDER_CREATED,
            "customer@example.com",
            "Subject",
            "Body"
    );

    @Test
    void rejectsNegativeFailureCount() {
        assertThrows(IllegalArgumentException.class, () -> new StubNotificationGateway(-1));
    }

    @Test
    void acceptsRepeatedSendWithSameIdempotencyKey() {
        StubNotificationGateway gateway = new StubNotificationGateway(0);

        assertEquals(NotificationDeliveryResult.ACCEPTED, gateway.send(message, "notification:1"));
        assertEquals(
                NotificationDeliveryResult.ACCEPTED,
                gateway.send(message, "notification:1")
        );
    }

    @Test
    void rejectsReusedIdempotencyKeyWithDifferentMessage() {
        StubNotificationGateway gateway = new StubNotificationGateway(0);
        NotificationMessage other = new NotificationMessage(
                message.notificationId(),
                message.orderId(),
                message.customerId(),
                message.channel(),
                message.type(),
                "other@example.com",
                message.subject(),
                message.body()
        );

        gateway.send(message, "notification:1");

        assertThrows(
                PermanentNotificationException.class,
                () -> gateway.send(other, "notification:1")
        );
    }

    @Test
    void failsTransientlyBeforeSucceeding() {
        StubNotificationGateway gateway = new StubNotificationGateway(2);

        assertThrows(
                TransientNotificationException.class,
                () -> gateway.send(message, "notification:1")
        );
        assertThrows(
                TransientNotificationException.class,
                () -> gateway.send(message, "notification:1")
        );
        assertEquals(
                NotificationDeliveryResult.ACCEPTED,
                gateway.send(message, "notification:1")
        );
    }
}
