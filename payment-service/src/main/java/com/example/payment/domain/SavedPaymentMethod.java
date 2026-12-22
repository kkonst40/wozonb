package com.example.payment.domain;

import java.time.Instant;
import java.util.UUID;

public record SavedPaymentMethod(
        UUID id,
        UUID customerId,
        String provider,
        String providerCustomerId,
        String providerPaymentMethodId,
        String tokenType,
        String brand,
        String last4,
        int expMonth,
        int expYear,
        String cardholderName,
        String billingCountry,
        String fingerprint,
        PaymentMethodStatus status,
        String providerChallengeId,
        String idempotencyKey,
        boolean defaultMethod,
        Instant createdAt,
        Instant lastUsedAt,
        Instant revokedAt
) {
}
