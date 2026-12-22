package com.example.payment.gateway;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;

@Service
@Primary
public class RetryingPaymentGateway implements PaymentGateway {

    private final PaymentGateway delegate;

    public RetryingPaymentGateway(@Qualifier("gatewayDelegate") PaymentGateway delegate) {
        this.delegate = delegate;
    }

    @Override
    public PaymentMethodDetails fetchPaymentMethod(String providerPaymentMethodId) {
        return delegate.fetchPaymentMethod(providerPaymentMethodId);
    }

    @Override
    public PaymentMethodDetails confirmPaymentMethod(String providerPaymentMethodId, String challengeId) {
        return delegate.confirmPaymentMethod(providerPaymentMethodId, challengeId);
    }

    @Override
    @Retryable(
            includes = TransientPaymentGatewayException.class,
            maxRetries = 2,
            delay = 100,
            jitter = 25,
            multiplier = 2,
            maxDelay = 1_000
    )
    public PaymentGatewayResult charge(PaymentCharge charge, String idempotencyKey) {
        return delegate.charge(charge, idempotencyKey);
    }

    @Override
    public PaymentLookupResult lookupCharge(PaymentCharge expectedCharge, String idempotencyKey) {
        return delegate.lookupCharge(expectedCharge, idempotencyKey);
    }
}
