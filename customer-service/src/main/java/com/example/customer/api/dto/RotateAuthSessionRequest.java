package com.example.customer.api.dto;

import java.time.Instant;
import java.util.UUID;

public record RotateAuthSessionRequest(
        UUID customerId,
        UUID sessionId,
        UUID oldTokenId,
        UUID newTokenId,
        Long authVersion,
        Instant newExpiresAt
) {
}
