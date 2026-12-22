package com.example.customer.api.dto;

import java.time.Instant;
import java.util.UUID;

public record CreateAuthSessionRequest(
        UUID customerId,
        UUID sessionId,
        UUID tokenId,
        Long authVersion,
        Instant expiresAt
) {
}
