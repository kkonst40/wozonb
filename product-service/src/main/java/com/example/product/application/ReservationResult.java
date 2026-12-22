package com.example.product.application;

import com.example.product.domain.ReservationStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReservationResult(
        UUID orderId,
        ReservationStatus status,
        List<ReservationItemResult> items,
        Instant expiresAt,
        boolean confirmedLate,
        Instant createdAt,
        Instant updatedAt,
        boolean replayed
) {
    public record ReservationItemResult(UUID productId, int quantity) {
    }
}
