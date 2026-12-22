package com.example.seller.application;

import java.util.UUID;

public record RevokeAuthSessionCommand(UUID sellerId, UUID sessionId) {
}
