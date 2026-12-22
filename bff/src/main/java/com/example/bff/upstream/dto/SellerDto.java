package com.example.bff.upstream.dto;

import com.example.bff.api.dto.MediaImageDto;

import java.time.Instant;
import java.util.UUID;

public record SellerDto(
        UUID sellerId,
        String name,
        String email,
        Instant createdAt,
        Instant updatedAt,
        MediaImageDto logo
) {
    public SellerDto(
            UUID sellerId,
            String name,
            String email,
            Instant createdAt,
            Instant updatedAt
    ) {
        this(sellerId, name, email, createdAt, updatedAt, null);
    }
}
