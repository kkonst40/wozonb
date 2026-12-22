package com.example.seller.api.dto;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

public record CreateAuthSessionRequest(
        @NotNull UUID sellerId,
        @NotNull UUID sessionId,
        @NotNull UUID tokenId,
        @NotNull Long authVersion,
        @NotNull Instant expiresAt
) {
}
