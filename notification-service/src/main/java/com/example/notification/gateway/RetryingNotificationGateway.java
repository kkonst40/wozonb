package com.example.notification.gateway;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;

@Service
@Primary
public class RetryingNotificationGateway implements NotificationGateway {

    private final NotificationGateway delegate;

    public RetryingNotificationGateway(@Qualifier("gatewayDelegate") NotificationGateway delegate) {
        this.delegate = delegate;
    }

    @Override
    @Retryable(
            includes = TransientNotificationException.class,
            maxRetries = 2,
            delay = 100,
            jitter = 25,
            multiplier = 2,
            maxDelay = 1_000
    )
    public NotificationDeliveryResult send(NotificationMessage message, String idempotencyKey) {
        return delegate.send(message, idempotencyKey);
    }
}
