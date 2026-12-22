package com.example.product.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReservationResponse(
        UUID orderId,
        String status,
        List<ReservationItemResponse> items,
        Instant expiresAt,
        boolean confirmedLate,
        Instant createdAt,
        Instant updatedAt
) {
    public record ReservationItemResponse(UUID productId, int quantity) {
    }
}
