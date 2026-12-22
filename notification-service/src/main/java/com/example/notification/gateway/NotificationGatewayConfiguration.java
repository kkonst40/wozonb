package com.example.notification.gateway;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class NotificationGatewayConfiguration {

    @Bean
    NotificationGateway gatewayDelegate(
            @Value("${app.gateway.mode:http}") String mode,
            @Qualifier("stubNotificationGateway") NotificationGateway stubNotificationGateway,
            @Qualifier("httpNotificationGateway") NotificationGateway httpNotificationGateway
    ) {
        return switch (mode) {
            case "stub" -> stubNotificationGateway;
            case "http" -> httpNotificationGateway;
            default -> throw new IllegalArgumentException(
                    "Unsupported app.gateway.mode: " + mode + " (expected stub or http)"
            );
        };
    }
}
