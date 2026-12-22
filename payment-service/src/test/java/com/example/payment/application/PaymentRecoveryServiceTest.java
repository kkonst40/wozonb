package com.example.payment.application;

import com.example.payment.domain.PaymentAttempt;
import com.example.payment.gateway.PaymentCharge;
import com.example.payment.gateway.PaymentGateway;
import com.example.payment.gateway.PaymentGatewayResult;
import com.example.payment.gateway.PaymentLookupResult;
import com.example.payment.gateway.PermanentPaymentGatewayException;
import com.example.payment.gateway.TransientPaymentGatewayException;
import com.example.payment.gateway.UnknownPaymentOutcomeException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentRecoveryServiceTest {

    private final PaymentGateway gateway = mock(PaymentGateway.class);
    private final PaymentChargeFactory chargeFactory = mock(PaymentChargeFactory.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final PaymentRecoveryService service =
            new PaymentRecoveryService(gateway, chargeFactory, meterRegistry);
    private final PaymentAttempt attempt = attempt();
    private final PaymentCharge charge = new PaymentCharge(
            attempt.paymentId(),
            attempt.orderId(),
            new BigDecimal("42.50"),
            "USD"
    );

    @Test
    void lookupDelegatesUsingStableIdempotencyKeyAndRecordsOutcome() {
        PaymentLookupResult found = PaymentLookupResult.found(
                new PaymentGatewayResult(PaymentGatewayResult.Status.APPROVED, "gateway-1"));
        when(chargeFactory.create(attempt)).thenReturn(charge);
        when(gateway.lookupCharge(charge, attempt.idempotencyKey())).thenReturn(found);

        PaymentLookupResult result = service.lookup(attempt, "manual");

        assertSame(found, result);
        verify(gateway).lookupCharge(charge, attempt.idempotencyKey());
        assertEquals(1.0, meterRegistry.find("payments.gateway.lookup")
                .tag("source", "manual").tag("result", "found").counter().count());
    }

    @Test
    void lookupRecordsUnknownWhenGatewayReturnsNull() {
        when(chargeFactory.create(attempt)).thenReturn(charge);
        when(gateway.lookupCharge(charge, attempt.idempotencyKey())).thenReturn(null);

        assertEquals(null, service.lookup(attempt, "auto_retry"));
        assertEquals(1.0, meterRegistry.find("payments.gateway.lookup")
                .tag("source", "auto_retry").tag("result", "unknown").counter().count());
    }

    @Test
    void lookupRethrowsTransientErrorsAndRecordsOutcome() {
        when(chargeFactory.create(attempt)).thenReturn(charge);
        when(gateway.lookupCharge(charge, attempt.idempotencyKey()))
                .thenThrow(new TransientPaymentGatewayException("temporary"));

        assertThrows(TransientPaymentGatewayException.class, () -> service.lookup(attempt, "manual"));
        assertEquals(1.0, meterRegistry.find("payments.gateway.lookup")
                .tag("source", "manual").tag("result", "transient").counter().count());
    }

    @Test
    void lookupRethrowsUnknownOutcomeErrorsAndRecordsOutcome() {
        when(chargeFactory.create(attempt)).thenReturn(charge);
        when(gateway.lookupCharge(charge, attempt.idempotencyKey()))
                .thenThrow(new UnknownPaymentOutcomeException("unknown"));

        assertThrows(UnknownPaymentOutcomeException.class, () -> service.lookup(attempt, "manual"));
        assertEquals(1.0, meterRegistry.find("payments.gateway.lookup")
                .tag("source", "manual").tag("result", "unknown").counter().count());
    }

    @Test
    void lookupRethrowsPermanentErrorsAndRecordsOutcome() {
        when(chargeFactory.create(attempt)).thenReturn(charge);
        when(gateway.lookupCharge(charge, attempt.idempotencyKey()))
                .thenThrow(new PermanentPaymentGatewayException("permanent"));

        assertThrows(PermanentPaymentGatewayException.class, () -> service.lookup(attempt, "manual"));
        assertEquals(1.0, meterRegistry.find("payments.gateway.lookup")
                .tag("source", "manual").tag("result", "permanent").counter().count());
    }

    @Test
    void chargeDelegatesUsingFactoryAndIdempotencyKey() {
        PaymentGatewayResult expected =
                new PaymentGatewayResult(PaymentGatewayResult.Status.APPROVED, "gateway-1");
        when(chargeFactory.create(attempt)).thenReturn(charge);
        when(gateway.charge(charge, attempt.idempotencyKey())).thenReturn(expected);

        assertSame(expected, service.charge(attempt));
        verify(gateway).charge(charge, attempt.idempotencyKey());
    }

    private PaymentAttempt attempt() {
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
                "UNSCHEDULED"
        );
    }
}
