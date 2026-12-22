package com.example.customer.api.dto;

import java.util.UUID;

public record RevokeAuthSessionRequest(
        UUID customerId,
        UUID sessionId
) {
}
