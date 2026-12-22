package com.example.bff.upstream.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CartSnapshotDto(
        UUID customerId,
        String currency,
        List<CartItemDto> items,
        int totalQuantity,
        Instant updatedAt
) {

    public record CartItemDto(
            UUID productId,
            int quantity,
            Instant addedAt,
            Instant updatedAt
    ) {
    }
}
