package com.example.bff.api.dto;

import java.time.Instant;
import java.util.UUID;

public record CustomerPaymentMethodResponse(
        UUID id,
        String brand,
        String last4,
        int expMonth,
        int expYear,
        String status,
        boolean isDefault,
        Instant createdAt,
        Instant revokedAt
) {
}
