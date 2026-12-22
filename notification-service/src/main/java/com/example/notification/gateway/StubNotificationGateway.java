package com.example.notification.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component("stubNotificationGateway")
public class StubNotificationGateway implements NotificationGateway {

    private static final Logger logger = LoggerFactory.getLogger(StubNotificationGateway.class);

    private final int failuresBeforeSuccess;
    private final ConcurrentMap<String, Integer> attemptsByKey = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, NotificationMessage> sentMessages = new ConcurrentHashMap<>();

    public StubNotificationGateway(
            @Value("${app.gateway.stub.fail-first-attempts:0}") int failuresBeforeSuccess
    ) {
        if (failuresBeforeSuccess < 0) {
            throw new IllegalArgumentException("Stub notification failure count cannot be negative");
        }
        this.failuresBeforeSuccess = failuresBeforeSuccess;
    }

    @Override
    public NotificationDeliveryResult send(NotificationMessage message, String idempotencyKey) {
        NotificationMessage sentMessage = sentMessages.get(idempotencyKey);
        if (sentMessage != null) {
            if (!sentMessage.equals(message)) {
                throw new PermanentNotificationException(
                        "Idempotency key was reused with a different notification request"
                );
            }
            return NotificationDeliveryResult.ACCEPTED;
        }

        int attempt = attemptsByKey.merge(idempotencyKey, 1, Integer::sum);
        if (attempt <= failuresBeforeSuccess) {
            throw new TransientNotificationException("Simulated temporary notification provider failure");
        }

        NotificationMessage previousMessage = sentMessages.putIfAbsent(idempotencyKey, message);
        if (previousMessage != null && !previousMessage.equals(message)) {
            throw new PermanentNotificationException(
                    "Idempotency key was reused with a different notification request"
            );
        }
        logger.info(
                "Accepted {} notification {} for recipient {}",
                message.channel(),
                message.notificationId(),
                message.recipient()
        );
        return NotificationDeliveryResult.ACCEPTED;
    }
}
