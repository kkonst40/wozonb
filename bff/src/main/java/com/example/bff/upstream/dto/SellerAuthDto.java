package com.example.bff.upstream.dto;

import java.time.Instant;
import java.util.UUID;

public record SellerAuthDto(
        UUID sellerId,
        String name,
        String email,
        Instant createdAt,
        Instant updatedAt,
        long authVersion
) {
}
