package com.example.bff.upstream.dto;

import java.time.Instant;
import java.util.UUID;

public record PaymentMethodDto(
        UUID id,
        UUID customerId,
        String brand,
        String last4,
        int expMonth,
        int expYear,
        String status,
        UUID mandateId,
        NextActionDto nextAction,
        boolean isDefault,
        Instant createdAt,
        Instant revokedAt
) {

    public record NextActionDto(
            String type,
            String challengeId
    ) {
    }
}
