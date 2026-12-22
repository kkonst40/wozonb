package com.example.payment.api.dto;

import java.time.Instant;
import java.util.UUID;

public record PaymentMethodResponse(
        UUID id,
        UUID customerId,
        String brand,
        String last4,
        int expMonth,
        int expYear,
        String status,
        UUID mandateId,
        NextAction nextAction,
        boolean isDefault,
        Instant createdAt,
        Instant revokedAt
) {

    public record NextAction(
            String type,
            String challengeId
    ) {
    }
}
