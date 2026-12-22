package com.example.bff.upstream.dto;

import com.example.bff.api.dto.MediaImageDto;

import java.time.Instant;
import java.util.UUID;

public record CustomerDto(
        UUID customerId,
        String email,
        String name,
        Instant createdAt,
        Instant updatedAt,
        MediaImageDto avatar
) {
    public CustomerDto(
            UUID customerId,
            String email,
            String name,
            Instant createdAt,
            Instant updatedAt
    ) {
        this(customerId, email, name, createdAt, updatedAt, null);
    }
}
