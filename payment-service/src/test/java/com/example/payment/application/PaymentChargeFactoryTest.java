package com.example.payment.application;

import com.example.payment.domain.PaymentAttempt;
import com.example.payment.gateway.PaymentCharge;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentChargeFactoryTest {

    private final PaymentChargeFactory factory = new PaymentChargeFactory();

    @Test
    void mapsAttemptToMerchantInitiatedSubsequentCharge() {
        PaymentAttempt attempt = attempt("UNSCHEDULED");

        PaymentCharge charge = factory.create(attempt);

        assertEquals(attempt.paymentId(), charge.paymentId());
        assertEquals(attempt.orderId(), charge.orderId());
        assertEquals(attempt.customerId(), charge.customerId());
        assertEquals(attempt.amount(), charge.amount());
        assertEquals(attempt.currency(), charge.currency());
        assertEquals(attempt.paymentMethodToken(), charge.paymentMethodId());
        assertEquals(attempt.providerMandateId(), charge.mandateId());
        assertEquals(attempt.initialNetworkTransactionId(), charge.initialNetworkTransactionId());
        assertEquals("UNSCHEDULED", charge.storedCredentialReason());
        assertEquals("SUBSEQUENT", charge.storedCredentialUsage());
        assertEquals("MERCHANT", charge.initiator());
        assertTrue(charge.capture());
    }

    @Test
    void defaultsMissingStoredCredentialReasonToUnscheduled() {
        PaymentCharge charge = factory.create(attempt(null));

        assertEquals("UNSCHEDULED", charge.storedCredentialReason());
    }

    private PaymentAttempt attempt(String storedCredentialReason) {
        return new PaymentAttempt(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("42.50"),
                "USD",
                "payment:1",
                1,
                null,
                UUID.randomUUID().toString(),
                "pm_token",
                UUID.randomUUID().toString(),
                "nti_1",
                storedCredentialReason
        );
    }
}
