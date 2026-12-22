package com.example.notification.application;

import com.example.notification.domain.NotificationAttempt;
import com.example.notification.domain.NotificationStatus;
import com.example.notification.messaging.contract.NotificationEvent;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
public class NotificationEventFactory {

    public NotificationEvent accepted(NotificationAttempt attempt) {
        return new NotificationEvent(
                UUID.randomUUID(),
                NotificationEvent.EVENT_TYPE_ACCEPTED,
                attempt.notificationId(),
                attempt.orderId(),
                attempt.customerId(),
                attempt.type().name(),
                attempt.channel().name(),
                attempt.recipient(),
                NotificationStatus.ACCEPTED.name(),
                null,
                Instant.now()
        );
    }

    public NotificationEvent sent(NotificationAttempt attempt) {
        return new NotificationEvent(
                UUID.randomUUID(),
                NotificationEvent.EVENT_TYPE_SENT,
                attempt.notificationId(),
                attempt.orderId(),
                attempt.customerId(),
                attempt.type().name(),
                attempt.channel().name(),
                attempt.recipient(),
                NotificationStatus.SENT.name(),
                null,
                Instant.now()
        );
    }

    public NotificationEvent failed(NotificationAttempt attempt, String failureReason) {
        return new NotificationEvent(
                UUID.randomUUID(),
                NotificationEvent.EVENT_TYPE_FAILED,
                attempt.notificationId(),
                attempt.orderId(),
                attempt.customerId(),
                attempt.type().name(),
                attempt.channel().name(),
                attempt.recipient(),
                NotificationStatus.FAILED.name(),
                failureReason,
                Instant.now()
        );
    }
}
