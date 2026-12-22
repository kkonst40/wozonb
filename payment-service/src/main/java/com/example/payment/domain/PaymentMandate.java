package com.example.payment.domain;

import java.time.Instant;
import java.util.UUID;

public record PaymentMandate(
        UUID id,
        UUID paymentMethodId,
        String providerMandateId,
        MandateType type,
        MandateStatus status,
        Instant consentAt,
        String consentIp,
        String consentUserAgent,
        String termsVersion,
        String initialNetworkTransactionId,
        String authenticationStatus,
        Long maxAmountMinor,
        String currency,
        String frequency,
        Instant nextChargeAt,
        Instant expiresAt,
        Instant revokedAt,
        Instant createdAt
) {
}
