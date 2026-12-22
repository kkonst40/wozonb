package com.example.seller.application;

import java.time.Instant;
import java.util.UUID;

public record SellerAuthResult(
        UUID sellerId,
        String name,
        String email,
        Instant createdAt,
        Instant updatedAt,
        long authVersion
) {
}
