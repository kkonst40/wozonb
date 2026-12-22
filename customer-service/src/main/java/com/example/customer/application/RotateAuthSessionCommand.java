package com.example.customer.application;

import java.time.Instant;
import java.util.UUID;

public record RotateAuthSessionCommand(
        UUID customerId,
        UUID sessionId,
        UUID oldTokenId,
        UUID newTokenId,
        Long authVersion,
        Instant newExpiresAt
) {
}
