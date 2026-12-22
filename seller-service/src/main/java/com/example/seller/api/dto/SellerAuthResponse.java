package com.example.seller.api.dto;

import java.time.Instant;
import java.util.UUID;

public record SellerAuthResponse(
        UUID sellerId,
        String name,
        String email,
        Instant createdAt,
        Instant updatedAt,
        long authVersion
) {
}
