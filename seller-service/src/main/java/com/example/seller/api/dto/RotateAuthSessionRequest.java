package com.example.seller.api.dto;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

public record RotateAuthSessionRequest(
        @NotNull UUID sellerId,
        @NotNull UUID sessionId,
        @NotNull UUID oldTokenId,
        @NotNull UUID newTokenId,
        @NotNull Long authVersion,
        @NotNull Instant newExpiresAt
) {
}
