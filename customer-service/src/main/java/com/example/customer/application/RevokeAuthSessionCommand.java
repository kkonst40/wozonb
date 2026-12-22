package com.example.customer.application;

import java.util.UUID;

public record RevokeAuthSessionCommand(
        UUID customerId,
        UUID sessionId
) {
}
