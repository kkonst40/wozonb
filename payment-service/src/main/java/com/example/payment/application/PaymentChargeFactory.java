package com.example.payment.application;

import com.example.payment.domain.PaymentAttempt;
import com.example.payment.gateway.PaymentCharge;
import org.springframework.stereotype.Component;

@Component
public class PaymentChargeFactory {

    public PaymentCharge create(PaymentAttempt attempt) {
        return new PaymentCharge(
                attempt.paymentId(),
                attempt.orderId(),
                attempt.customerId(),
                attempt.amount(),
                attempt.currency(),
                attempt.paymentMethodToken(),
                attempt.providerMandateId(),
                attempt.initialNetworkTransactionId(),
                true,
                "MERCHANT",
                attempt.storedCredentialReason() == null
                        ? "UNSCHEDULED"
                        : attempt.storedCredentialReason(),
                "SUBSEQUENT"
        );
    }
}
