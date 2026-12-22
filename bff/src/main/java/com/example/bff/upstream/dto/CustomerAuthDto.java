package com.example.bff.upstream.dto;

import java.time.Instant;
import java.util.UUID;

public record CustomerAuthDto(
        UUID customerId,
        String email,
        String name,
        Instant createdAt,
        Instant updatedAt,
        long authVersion
) {
}
