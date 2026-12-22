package com.example.customer.application;

import java.time.Instant;
import java.util.UUID;

public record CustomerAuthResult(
        UUID customerId,
        String email,
        String name,
        Instant createdAt,
        Instant updatedAt,
        long authVersion
) {
}
