package com.example.seller.application;

import java.util.UUID;

public record AuthStateCommand(UUID sellerId, UUID sessionId, long authVersion) {
}
