package com.example.payment.gateway;

import java.math.BigDecimal;
import java.util.UUID;

public record PaymentCharge(
        UUID paymentId,
        UUID orderId,
        UUID customerId,
        BigDecimal amount,
        String currency,
        String paymentMethodId,
        String mandateId,
        String initialNetworkTransactionId,
        boolean capture,
        String initiator,
        String storedCredentialReason,
        String storedCredentialUsage
) {

    public PaymentCharge(
            UUID paymentId,
            UUID orderId,
            BigDecimal amount,
            String currency
    ) {
        this(
                paymentId,
                orderId,
                null,
                amount,
                currency,
                null,
                null,
                null,
                true,
                "MERCHANT",
                "UNSCHEDULED",
                "SUBSEQUENT"
        );
    }
}
