package com.example.payment.gateway;

public record PaymentMethodDetails(
        String providerPaymentMethodId,
        String providerCustomerId,
        String providerMandateId,
        String networkTransactionId,
        GatewayPaymentMethodStatus status,
        String challengeId,
        CardDetails card,
        String mandateType,
        String termsVersion
) {
}
