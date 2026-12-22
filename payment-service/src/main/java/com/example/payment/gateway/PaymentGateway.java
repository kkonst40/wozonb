package com.example.payment.gateway;

public interface PaymentGateway {

    PaymentMethodDetails fetchPaymentMethod(String providerPaymentMethodId);

    PaymentMethodDetails confirmPaymentMethod(String providerPaymentMethodId, String challengeId);

    PaymentGatewayResult charge(PaymentCharge charge, String idempotencyKey);

    PaymentLookupResult lookupCharge(PaymentCharge expectedCharge, String idempotencyKey);
}
