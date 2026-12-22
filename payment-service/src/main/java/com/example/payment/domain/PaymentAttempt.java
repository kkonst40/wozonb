package com.example.payment.domain;

import java.math.BigDecimal;
import java.util.UUID;

public record PaymentAttempt(
        UUID paymentId,
        UUID orderId,
        UUID customerId,
        BigDecimal amount,
        String currency,
        String idempotencyKey,
        int attemptCount,
        String lastError,
        String paymentMethodId,
        String paymentMethodToken,
        String mandateId,
        String providerMandateId,
        String initialNetworkTransactionId,
        String storedCredentialReason,
        java.time.Instant chargeDeadlineAt,
        int reconciliationAttemptCount,
        UUID claimToken
) {

    public PaymentAttempt(
            UUID paymentId,
            UUID orderId,
            UUID customerId,
            BigDecimal amount,
            String currency,
            String idempotencyKey,
            int attemptCount,
            String lastError,
            String paymentMethodId,
            String paymentMethodToken,
            String mandateId,
            String providerMandateId,
            String initialNetworkTransactionId,
            String storedCredentialReason,
            java.time.Instant chargeDeadlineAt,
            int reconciliationAttemptCount
    ) {
        this(
                paymentId,
                orderId,
                customerId,
                amount,
                currency,
                idempotencyKey,
                attemptCount,
                lastError,
                paymentMethodId,
                paymentMethodToken,
                mandateId,
                providerMandateId,
                initialNetworkTransactionId,
                storedCredentialReason,
                chargeDeadlineAt,
                reconciliationAttemptCount,
                null
        );
    }

    public PaymentAttempt(
            UUID paymentId,
            UUID orderId,
            UUID customerId,
            BigDecimal amount,
            String currency,
            String idempotencyKey,
            int attemptCount,
            String lastError,
            String paymentMethodId,
            String paymentMethodToken,
            String mandateId,
            String initialNetworkTransactionId,
            String storedCredentialReason
    ) {
        this(
                paymentId,
                orderId,
                customerId,
                amount,
                currency,
                idempotencyKey,
                attemptCount,
                lastError,
                paymentMethodId,
                paymentMethodToken,
                mandateId,
                null,
                initialNetworkTransactionId,
                storedCredentialReason,
                java.time.Instant.MAX,
                0
        );
    }

    public PaymentAttempt(
            UUID paymentId,
            UUID orderId,
            BigDecimal amount,
            String currency,
            String idempotencyKey,
            int attemptCount,
            String lastError
    ) {
        this(
                paymentId,
                orderId,
                null,
                amount,
                currency,
                idempotencyKey,
                attemptCount,
                lastError,
                null,
                null,
                null,
                null,
                null,
                null,
                java.time.Instant.MAX,
                0
        );
    }

    public PaymentAttempt(
            UUID paymentId,
            UUID orderId,
            BigDecimal amount,
            String currency,
            String idempotencyKey,
            int attemptCount
    ) {
        this(paymentId, orderId, amount, currency, idempotencyKey, attemptCount, null);
    }
}
