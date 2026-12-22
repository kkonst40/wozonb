package com.example.notification.api;

import com.example.notification.api.dto.NotificationResponse;
import com.example.notification.domain.Notification;
import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationStatus;
import com.example.notification.domain.NotificationType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NotificationMapperTest {

    private final NotificationMapper mapper = new NotificationMapper();

    @Test
    void mapsAllNotificationFields() {
        UUID id = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-08T10:00:00Z");
        Instant acceptedAt = Instant.parse("2026-12-08T10:01:00Z");
        Instant sentAt = Instant.parse("2026-12-08T10:02:00Z");
        Instant readAt = Instant.parse("2026-12-08T10:03:00Z");
        Notification notification = new Notification(
                id,
                orderId,
                paymentId,
                customerId,
                NotificationChannel.EMAIL,
                NotificationType.PAYMENT_SUCCEEDED,
                "customer@example.com",
                "subject",
                "body",
                NotificationStatus.SENT,
                2,
                "warning",
                createdAt,
                acceptedAt,
                sentAt,
                readAt
        );

        NotificationResponse response = mapper.toResponse(notification);

        assertEquals(id, response.id());
        assertEquals(orderId, response.orderId());
        assertEquals(paymentId, response.paymentId());
        assertEquals(customerId, response.customerId());
        assertEquals("EMAIL", response.channel());
        assertEquals("PAYMENT_SUCCEEDED", response.type());
        assertEquals("customer@example.com", response.recipient());
        assertEquals("subject", response.subject());
        assertEquals("body", response.body());
        assertEquals("SENT", response.status());
        assertEquals(2, response.attemptCount());
        assertEquals("warning", response.lastError());
        assertEquals(createdAt, response.createdAt());
        assertEquals(acceptedAt, response.acceptedAt());
        assertEquals(sentAt, response.sentAt());
        assertEquals(readAt, response.readAt());
    }

    @Test
    void mapsNullTimestampsAndOptionalFields() {
        Notification notification = new Notification(
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                UUID.randomUUID(),
                NotificationChannel.EMAIL,
                NotificationType.ORDER_CREATED,
                "customer@example.com",
                "subject",
                "body",
                NotificationStatus.PENDING,
                0,
                null,
                Instant.now(),
                null,
                null,
                null
        );

        NotificationResponse response = mapper.toResponse(notification);

        assertNull(response.paymentId());
        assertNull(response.lastError());
        assertNull(response.acceptedAt());
        assertNull(response.sentAt());
        assertNull(response.readAt());
    }
}
