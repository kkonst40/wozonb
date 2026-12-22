package com.example.seller.application;

import java.time.Instant;
import java.util.UUID;

public record CreateAuthSessionCommand(
        UUID sellerId,
        UUID sessionId,
        UUID tokenId,
        long authVersion,
        Instant expiresAt
) {
}
