package com.example.customer.api.dto;

import java.util.UUID;

public record AuthStateRequest(
        UUID customerId,
        UUID sessionId,
        Long authVersion
) {
}
