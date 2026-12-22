package com.example.payment.gateway;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PaymentGatewayConfiguration {

    @Bean
    PaymentGateway gatewayDelegate(
            @Value("${app.gateway.mode:http}") String mode,
            @Qualifier("stubPaymentGateway") PaymentGateway stubPaymentGateway,
            @Qualifier("httpPaymentGateway") PaymentGateway httpPaymentGateway
    ) {
        return switch (mode) {
            case "stub" -> stubPaymentGateway;
            case "http" -> httpPaymentGateway;
            default -> throw new IllegalArgumentException(
                    "Unsupported app.gateway.mode: " + mode + " (expected stub or http)"
            );
        };
    }
}
