package com.example.notification.api;

import com.example.notification.api.dto.NotificationResponse;
import com.example.notification.domain.Notification;
import org.springframework.stereotype.Component;

@Component
public class NotificationMapper {

    public NotificationResponse toResponse(Notification notification) {
        return new NotificationResponse(
                notification.id(),
                notification.orderId(),
                notification.paymentId(),
                notification.customerId(),
                notification.channel().name(),
                notification.type().name(),
                notification.recipient(),
                notification.subject(),
                notification.body(),
                notification.status().name(),
                notification.attemptCount(),
                notification.lastError(),
                notification.createdAt(),
                notification.acceptedAt(),
                notification.sentAt(),
                notification.readAt()
        );
    }
}
