package com.example.customer.application;

import java.time.Instant;
import java.util.UUID;

public record CreateAuthSessionCommand(
        UUID customerId,
        UUID sessionId,
        UUID tokenId,
        Long authVersion,
        Instant expiresAt
) {
}
