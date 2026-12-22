package com.example.payment.application;

import com.example.payment.domain.PaymentAttempt;
import com.example.payment.gateway.PaymentGatewayResult;
import com.example.payment.gateway.PaymentLookupResult;
import com.example.payment.gateway.PermanentPaymentGatewayException;
import com.example.payment.gateway.TransientPaymentGatewayException;
import com.example.payment.gateway.UnknownPaymentOutcomeException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentReconciliationWorkerTest {

    private final PaymentProcessingService processingService = mock(PaymentProcessingService.class);
    private final PaymentRecoveryService recoveryService = mock(PaymentRecoveryService.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final PaymentReconciliationWorker worker =
            new PaymentReconciliationWorker(processingService, recoveryService, meterRegistry);

    @Test
    void completesReconciliationWhenChargeIsFound() {
        PaymentAttempt attempt = attempt();
        PaymentGatewayResult result = new PaymentGatewayResult(
                PaymentGatewayResult.Status.APPROVED, "gateway-1");
        when(processingService.claimDueReconciliation()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_reconciliation"))
                .thenReturn(PaymentLookupResult.found(result));

        worker.reconcilePayments();

        verify(processingService).complete(attempt, result);
        verify(processingService, never()).deferReconciliation(any(), anyString());
        verify(processingService, never()).failReconciliation(any(), anyString());
    }

    @Test
    void defersWhenFoundChargeHasNoOutcome() {
        PaymentAttempt attempt = attempt();
        when(processingService.claimDueReconciliation()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_reconciliation"))
                .thenReturn(PaymentLookupResult.found(null));

        worker.reconcilePayments();

        verify(processingService).deferReconciliation(
                attempt, "Payment gateway found a charge without an outcome");
        verify(processingService, never()).complete(any(), any());
    }

    @Test
    void failsPaymentWhenGatewayConfirmsNoCharge() {
        PaymentAttempt attempt = attempt();
        when(processingService.claimDueReconciliation()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_reconciliation"))
                .thenReturn(PaymentLookupResult.notFound());

        worker.reconcilePayments();

        verify(processingService).failReconciliation(
                attempt,
                "Payment gateway confirmed no charge for the idempotency key"
        );
    }

    @Test
    void defersWhenGatewayCannotDetermineOutcome() {
        PaymentAttempt attempt = attempt();
        when(processingService.claimDueReconciliation()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_reconciliation"))
                .thenReturn(PaymentLookupResult.unknown());

        worker.reconcilePayments();

        verify(processingService).deferReconciliation(
                attempt,
                "Payment gateway could not determine the charge outcome"
        );
    }

    @Test
    void defersWhenLookupReturnsNoStatus() {
        PaymentAttempt attempt = attempt();
        when(processingService.claimDueReconciliation()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_reconciliation")).thenReturn(null);

        worker.reconcilePayments();

        verify(processingService).deferReconciliation(
                attempt,
                "Payment gateway returned no reconciliation status"
        );
    }

    @Test
    void defersOnTransientUnknownOrPermanentGatewayErrors() {
        PaymentAttempt transientAttempt = attempt();
        PaymentAttempt unknownAttempt = attempt();
        PaymentAttempt permanentAttempt = attempt();
        when(processingService.claimDueReconciliation())
                .thenReturn(List.of(transientAttempt, unknownAttempt, permanentAttempt));
        when(recoveryService.lookup(transientAttempt, "auto_reconciliation"))
                .thenThrow(new TransientPaymentGatewayException("temporary"));
        when(recoveryService.lookup(unknownAttempt, "auto_reconciliation"))
                .thenThrow(new UnknownPaymentOutcomeException("unknown"));
        when(recoveryService.lookup(permanentAttempt, "auto_reconciliation"))
                .thenThrow(new PermanentPaymentGatewayException("permanent"));

        worker.reconcilePayments();

        verify(processingService).deferReconciliation(transientAttempt, "temporary");
        verify(processingService).deferReconciliation(unknownAttempt, "unknown");
        verify(processingService).deferReconciliation(permanentAttempt, "permanent");
    }

    @Test
    void usesDefaultReasonWhenGatewayErrorHasNoMessage() {
        PaymentAttempt attempt = attempt();
        when(processingService.claimDueReconciliation()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_reconciliation"))
                .thenThrow(new TransientPaymentGatewayException(null));

        worker.reconcilePayments();

        verify(processingService).deferReconciliation(
                attempt,
                "Payment gateway outcome remains unknown"
        );
    }

    @Test
    void leavesLeaseInPlaceOnUnexpectedErrorAndContinuesWithNextAttempt() {
        PaymentAttempt failing = attempt();
        PaymentAttempt next = attempt();
        when(processingService.claimDueReconciliation()).thenReturn(List.of(failing, next));
        when(recoveryService.lookup(failing, "auto_reconciliation"))
                .thenThrow(new IllegalStateException("boom"));
        when(recoveryService.lookup(next, "auto_reconciliation"))
                .thenReturn(PaymentLookupResult.notFound());

        worker.reconcilePayments();

        verify(processingService, never()).deferReconciliation(failing, "boom");
        verify(processingService).failReconciliation(
                next,
                "Payment gateway confirmed no charge for the idempotency key"
        );
    }

    private PaymentAttempt attempt() {
        return new PaymentAttempt(
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("42.50"),
                "USD",
                "payment:1",
                1
        );
    }
}
