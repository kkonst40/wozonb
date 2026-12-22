package com.example.customer.api.dto;

import java.time.Instant;
import java.util.UUID;

public record CustomerAuthResponse(
        UUID customerId,
        String email,
        String name,
        Instant createdAt,
        Instant updatedAt,
        long authVersion
) {
}
