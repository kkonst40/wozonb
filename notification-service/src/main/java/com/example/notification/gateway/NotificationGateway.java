package com.example.notification.gateway;

public interface NotificationGateway {

    NotificationDeliveryResult send(NotificationMessage message, String idempotencyKey);
}
