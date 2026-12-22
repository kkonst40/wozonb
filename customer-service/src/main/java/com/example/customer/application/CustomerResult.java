package com.example.customer.application;

import java.time.Instant;
import java.util.UUID;

public record CustomerResult(
        UUID customerId,
        String email,
        String name,
        Instant createdAt,
        Instant updatedAt
) {
}
