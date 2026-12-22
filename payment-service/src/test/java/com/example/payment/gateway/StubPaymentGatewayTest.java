package com.example.payment.gateway;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StubPaymentGatewayTest {

    private final PaymentCharge charge = charge(new BigDecimal("42.50"));

    private PaymentCharge charge(BigDecimal amount) {
        return new PaymentCharge(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                amount,
                "USD",
                "pm_stub_visa_4242",
                "mandate_stub_4242",
                "nti_stub_4242",
                true,
                "MERCHANT",
                "UNSCHEDULED",
                "SUBSEQUENT"
        );
    }

    @Test
    void returnsSameResultForRepeatedChargeWithSameIdempotencyKey() {
        StubPaymentGateway gateway = new StubPaymentGateway(0);

        PaymentGatewayResult first = gateway.charge(charge, "payment:1");
        PaymentGatewayResult second = gateway.charge(charge, "payment:1");

        assertSame(first, second);
        assertEquals(PaymentGatewayResult.Status.APPROVED, second.status());
        assertEquals("stub-payment:1", second.gatewayReference());
    }

    @Test
    void rejectsReusedIdempotencyKeyWithDifferentCharge() {
        StubPaymentGateway gateway = new StubPaymentGateway(0);
        PaymentCharge otherCharge = charge(new BigDecimal("10.00"));

        gateway.charge(charge, "payment:1");

        assertThrows(
                PermanentPaymentGatewayException.class,
                () -> gateway.charge(otherCharge, "payment:1")
        );
    }

    @Test
    void failsTransientlyBeforeSucceeding() {
        StubPaymentGateway gateway = new StubPaymentGateway(2);

        assertThrows(TransientPaymentGatewayException.class, () -> gateway.charge(charge, "payment:1"));
        assertThrows(TransientPaymentGatewayException.class, () -> gateway.charge(charge, "payment:1"));
        assertEquals(PaymentGatewayResult.Status.APPROVED, gateway.charge(charge, "payment:1").status());
    }

    @Test
    void lookupFindsPersistedOutcomeForReconciliation() {
        StubPaymentGateway gateway = new StubPaymentGateway(0);
        PaymentGatewayResult charged = gateway.charge(charge, "payment:lookup");

        PaymentLookupResult found = gateway.lookupCharge(charge, "payment:lookup");

        assertEquals(PaymentLookupResult.Status.FOUND, found.status());
        assertSame(charged, found.result());
        assertEquals(
                PaymentLookupResult.Status.NOT_FOUND,
                gateway.lookupCharge(charge, "missing").status()
        );
    }

    @Test
    void requiresTheMockThreeDsChallengeToConfirm() {
        StubPaymentGateway gateway = new StubPaymentGateway(0);

        PaymentMethodDetails pending = gateway.fetchPaymentMethod("pm_stub_3ds");
        assertThrows(
                PermanentPaymentGatewayException.class,
                () -> gateway.confirmPaymentMethod("pm_stub_3ds", "wrong")
        );
        assertEquals(
                GatewayPaymentMethodStatus.REQUIRES_ACTION,
                gateway.fetchPaymentMethod("pm_stub_3ds").status()
        );

        assertEquals(
                GatewayPaymentMethodStatus.ACTIVE,
                gateway.confirmPaymentMethod("pm_stub_3ds", pending.challengeId()).status()
        );
    }
}
