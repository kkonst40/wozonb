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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentRetryWorkerTest {

    private final PaymentProcessingService processingService = mock(PaymentProcessingService.class);
    private final PaymentRecoveryService recoveryService = mock(PaymentRecoveryService.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final PaymentRetryWorker worker = new PaymentRetryWorker(
            processingService,
            recoveryService,
            meterRegistry
    );

    @Test
    void firstAttemptChargesWithoutLookup() {
        PaymentAttempt attempt = attempt(1);
        PaymentGatewayResult result = approved();
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(processingService.validateBeforeCharge(attempt)).thenReturn(null);
        when(recoveryService.charge(attempt)).thenReturn(result);

        worker.processDuePayments();

        verify(recoveryService, never()).lookup(any(), any());
        verify(recoveryService).charge(attempt);
        verify(processingService).complete(attempt, result);
    }

    @Test
    void repeatedAttemptLooksUpBeforeCharging() {
        PaymentAttempt attempt = attempt(2);
        PaymentGatewayResult result = approved();
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(processingService.validateBeforeCharge(attempt)).thenReturn(null);
        when(recoveryService.lookup(attempt, "auto_retry"))
                .thenReturn(PaymentLookupResult.found(result));

        worker.processDuePayments();

        verify(recoveryService).lookup(attempt, "auto_retry");
        verify(recoveryService, never()).charge(any());
        verify(processingService).complete(attempt, result);
    }

    @Test
    void repeatedAttemptChargesOnlyWhenLookupSaysNotFound() {
        PaymentAttempt attempt = attempt(2);
        PaymentGatewayResult result = approved();
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(processingService.validateBeforeCharge(attempt)).thenReturn(null);
        when(recoveryService.lookup(attempt, "auto_retry"))
                .thenReturn(PaymentLookupResult.notFound());
        when(recoveryService.charge(attempt)).thenReturn(result);

        worker.processDuePayments();

        verify(recoveryService).lookup(attempt, "auto_retry");
        verify(recoveryService).charge(attempt);
        verify(processingService).complete(attempt, result);
    }

    @Test
    void failsPaymentWithoutSavedMethodAndRecordsMetric() {
        PaymentAttempt attempt = attempt(1, null, null, null);
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));

        worker.processDuePayments();

        verify(processingService).fail(attempt, "No saved payment method");
        verify(recoveryService, never()).charge(any());
        assertEquals(1.0, meterRegistry.find("payments.mit.unusable_payment_method").counter().count());
    }

    @Test
    void failsPaymentWithoutSavedMethodUsingExistingError() {
        PaymentAttempt attempt = attempt(1, null, null, "previous failure");
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));

        worker.processDuePayments();

        verify(processingService).fail(attempt, "previous failure");
    }

    @Test
    void failsPaymentWithoutToken() {
        PaymentAttempt attempt = attempt(1, UUID.randomUUID().toString(), null, null);
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));

        worker.processDuePayments();

        verify(processingService).fail(attempt, "No saved payment method");
        verify(recoveryService, never()).charge(any());
    }

    @Test
    void failsPaymentWhenPreChargeValidationRejectsIt() {
        PaymentAttempt attempt = attempt(1);
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(processingService.validateBeforeCharge(attempt)).thenReturn("Payment method is not active");

        worker.processDuePayments();

        verify(processingService).fail(attempt, "Payment method is not active");
        verify(recoveryService, never()).charge(any());
        assertEquals(1.0, meterRegistry.find("payments.mit.unusable_payment_method").counter().count());
    }

    @Test
    void schedulesRetryOnTransientChargeFailure() {
        PaymentAttempt attempt = attempt(1);
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(recoveryService.charge(attempt))
                .thenThrow(new TransientPaymentGatewayException("gateway timeout"));
        when(processingService.retry(attempt, "gateway timeout")).thenReturn(false);

        worker.processDuePayments();

        verify(processingService).retry(attempt, "gateway timeout");
        verify(processingService, never()).fail(any(), any());
    }

    @Test
    void requiresReconciliationWhenTransientChargeFailureExhaustsBudget() {
        PaymentAttempt attempt = attempt(1);
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(recoveryService.charge(attempt))
                .thenThrow(new TransientPaymentGatewayException("gateway timeout"));
        when(processingService.retry(attempt, "gateway timeout")).thenReturn(true);

        worker.processDuePayments();

        verify(processingService).retry(attempt, "gateway timeout");
        verify(processingService, never()).complete(any(), any());
    }

    @Test
    void failsPaymentOnPermanentChargeFailure() {
        PaymentAttempt attempt = attempt(1);
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(recoveryService.charge(attempt))
                .thenThrow(new PermanentPaymentGatewayException("card blocked"));

        worker.processDuePayments();

        verify(processingService).fail(attempt, "card blocked");
        verify(processingService, never()).retry(any(), any());
    }

    @Test
    void requiresReconciliationOnUnknownChargeOutcome() {
        PaymentAttempt attempt = attempt(1);
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(recoveryService.charge(attempt))
                .thenThrow(new UnknownPaymentOutcomeException("ambiguous"));

        worker.processDuePayments();

        verify(processingService).requireReconciliation(attempt, "ambiguous");
        verify(processingService, never()).fail(any(), any());
    }

    @Test
    void schedulesRetryWhenLookupFailsTransiently() {
        PaymentAttempt attempt = attempt(2);
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_retry"))
                .thenThrow(new TransientPaymentGatewayException("lookup timeout"));
        when(processingService.retry(attempt, "lookup timeout")).thenReturn(false);

        worker.processDuePayments();

        verify(processingService).retry(attempt, "lookup timeout");
        verify(recoveryService, never()).charge(any());
    }

    @Test
    void requiresReconciliationWhenLookupIsNotUsable() {
        PaymentAttempt permanent = attempt(2);
        PaymentAttempt unknown = attempt(2);
        when(processingService.claimDuePayments()).thenReturn(List.of(permanent, unknown));
        when(recoveryService.lookup(permanent, "auto_retry"))
                .thenThrow(new PermanentPaymentGatewayException("bad lookup"));
        when(recoveryService.lookup(unknown, "auto_retry"))
                .thenThrow(new UnknownPaymentOutcomeException("unknown lookup"));

        worker.processDuePayments();

        verify(processingService).requireReconciliation(permanent, "bad lookup");
        verify(processingService).requireReconciliation(unknown, "unknown lookup");
        verify(recoveryService, never()).charge(any());
    }

    @Test
    void requiresReconciliationWhenLookupReturnsNoStatus() {
        PaymentAttempt attempt = attempt(2);
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_retry")).thenReturn(null);

        worker.processDuePayments();

        verify(processingService).requireReconciliation(attempt, "Payment gateway returned no lookup status");
    }

    @Test
    void requiresReconciliationWhenFoundLookupHasNoResult() {
        PaymentAttempt attempt = attempt(2);
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_retry"))
                .thenReturn(PaymentLookupResult.found(null));

        worker.processDuePayments();

        verify(processingService).requireReconciliation(
                attempt, "Payment gateway found a charge without an outcome");
    }

    @Test
    void completesUsingFoundLookupResult() {
        PaymentAttempt attempt = attempt(2);
        PaymentGatewayResult declined = new PaymentGatewayResult(
                PaymentGatewayResult.Status.DECLINED, null);
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_retry"))
                .thenReturn(PaymentLookupResult.found(declined));

        worker.processDuePayments();

        verify(processingService).complete(attempt, declined);
        verify(recoveryService, never()).charge(any());
    }

    @Test
    void requiresReconciliationWhenLookupOutcomeIsUnknown() {
        PaymentAttempt attempt = attempt(2);
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_retry"))
                .thenReturn(PaymentLookupResult.unknown());

        worker.processDuePayments();

        verify(processingService).requireReconciliation(
                attempt,
                "Payment gateway could not determine the charge outcome"
        );
    }

    @Test
    void chargesWhenLookupConfirmsNoExistingCharge() {
        PaymentAttempt attempt = attempt(2);
        PaymentGatewayResult approved = approved();
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_retry"))
                .thenReturn(PaymentLookupResult.notFound());
        when(recoveryService.charge(attempt)).thenReturn(approved);

        worker.processDuePayments();

        verify(recoveryService).charge(attempt);
        verify(processingService).complete(attempt, approved);
    }

    @Test
    void repeatedAttemptWithMissingMethodLooksUpBeforeFailing() {
        PaymentAttempt attempt = attempt(2, null, null, null);
        PaymentGatewayResult result = approved();
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_retry"))
                .thenReturn(PaymentLookupResult.found(result));

        worker.processDuePayments();

        verify(recoveryService).lookup(attempt, "auto_retry");
        verify(processingService).complete(attempt, result);
        verify(processingService, never()).fail(any(), any());
        verify(processingService, never()).validateBeforeCharge(any());
    }

    @Test
    void repeatedAttemptValidatesOnlyAfterLookupConfirmsNoCharge() {
        PaymentAttempt attempt = attempt(2);
        when(processingService.claimDuePayments()).thenReturn(List.of(attempt));
        when(recoveryService.lookup(attempt, "auto_retry"))
                .thenReturn(PaymentLookupResult.notFound());
        when(processingService.validateBeforeCharge(attempt))
                .thenReturn("Payment card is expired");

        worker.processDuePayments();

        verify(recoveryService).lookup(attempt, "auto_retry");
        verify(processingService).validateBeforeCharge(attempt);
        verify(processingService).fail(attempt, "Payment card is expired");
        verify(recoveryService, never()).charge(any());
    }

    @Test
    void unexpectedErrorOnOneAttemptDoesNotStopTheBatch() {
        PaymentAttempt failing = attempt(1);
        PaymentAttempt succeeding = attempt(1);
        PaymentGatewayResult approved = approved();
        when(processingService.claimDuePayments()).thenReturn(List.of(failing, succeeding));
        when(recoveryService.charge(failing)).thenThrow(new IllegalStateException("boom"));
        when(recoveryService.charge(succeeding)).thenReturn(approved);

        worker.processDuePayments();

        verify(processingService).complete(succeeding, approved);
        verify(processingService, never()).complete(failing, approved);
    }

    private PaymentAttempt attempt(int attemptCount) {
        return new PaymentAttempt(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("42.50"),
                "USD",
                "payment:1",
                attemptCount,
                null,
                UUID.randomUUID().toString(),
                "pm_test_visa",
                UUID.randomUUID().toString(),
                "nti_test_pm_test_visa",
                "UNSCHEDULED"
        );
    }

    private PaymentAttempt attempt(int attemptCount, String paymentMethodId, String paymentMethodToken,
                                   String lastError) {
        return new PaymentAttempt(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("42.50"),
                "USD",
                "payment:1",
                attemptCount,
                lastError,
                paymentMethodId,
                paymentMethodToken,
                UUID.randomUUID().toString(),
                "nti_test",
                "UNSCHEDULED"
        );
    }

    private PaymentGatewayResult approved() {
        return new PaymentGatewayResult(PaymentGatewayResult.Status.APPROVED, "gateway-1");
    }
}
