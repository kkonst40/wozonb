package com.example.seller.application;

import java.time.Instant;
import java.util.UUID;

public record RotateAuthSessionCommand(
        UUID sellerId,
        UUID sessionId,
        UUID oldTokenId,
        UUID newTokenId,
        long authVersion,
        Instant newExpiresAt
) {
}
