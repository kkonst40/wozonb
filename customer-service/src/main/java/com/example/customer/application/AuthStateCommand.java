package com.example.customer.application;

import java.util.UUID;

public record AuthStateCommand(
        UUID customerId,
        UUID sessionId,
        Long authVersion
) {
}
