package com.example.seller.api.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record AuthStateRequest(
        @NotNull UUID sellerId,
        @NotNull UUID sessionId,
        @NotNull Long authVersion
) {
}
