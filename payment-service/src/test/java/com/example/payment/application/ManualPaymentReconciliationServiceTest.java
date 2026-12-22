package com.example.payment.application;

import com.example.payment.domain.PaymentAttempt;
import com.example.payment.domain.PaymentStatus;
import com.example.payment.gateway.PaymentGatewayResult;
import com.example.payment.gateway.PaymentLookupResult;
import com.example.payment.gateway.TransientPaymentGatewayException;
import com.example.payment.repository.ManualReconciliationEntry;
import com.example.payment.repository.PaymentRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ManualPaymentReconciliationServiceTest {

    private static final UUID PAYMENT_ID = UUID.randomUUID();
    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    private final PaymentRepository paymentRepository = mock(PaymentRepository.class);
    private final PaymentProcessingService processingService = mock(PaymentProcessingService.class);
    private final PaymentRecoveryService recoveryService = mock(PaymentRecoveryService.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final ManualPaymentReconciliationService service =
            new ManualPaymentReconciliationService(
                    paymentRepository, processingService, recoveryService, meterRegistry);
    private final PaymentAttempt attempt = attempt();
    private final PaymentGatewayResult approved =
            new PaymentGatewayResult(PaymentGatewayResult.Status.APPROVED, "gateway-1");
    private final PaymentGatewayResult declined =
            new PaymentGatewayResult(PaymentGatewayResult.Status.DECLINED, null);

    @BeforeEach
    void defaultStubs() {
        when(paymentRepository.findStatusById(PAYMENT_ID))
                .thenReturn(Optional.of(PaymentStatus.MANUAL_RECONCILIATION_REQUIRED));
        when(paymentRepository.findAttemptById(PAYMENT_ID)).thenReturn(Optional.of(attempt));
        when(paymentRepository.findManualEntry(PAYMENT_ID))
                .thenReturn(Optional.of(entry(PaymentStatus.MANUAL_RECONCILIATION_REQUIRED)));
        when(processingService.claimManualReconciliation(PAYMENT_ID, "op", "note"))
                .thenReturn(Optional.of(attempt));
    }

    @Test
    void rejectsMissingPayment() {
        when(paymentRepository.findStatusById(PAYMENT_ID)).thenReturn(Optional.empty());

        assertThrows(PaymentNotFoundException.class,
                () -> service.reconcile(PAYMENT_ID, ManualReconciliationMode.RECONCILE, "op", "note"));
    }

    @Test
    void rejectsPaymentThatIsNotAwaitingManualReconciliation() {
        when(paymentRepository.findStatusById(PAYMENT_ID)).thenReturn(Optional.of(PaymentStatus.SUCCEEDED));

        assertThrows(ManualReconciliationConflictException.class,
                () -> service.reconcile(PAYMENT_ID, ManualReconciliationMode.RECONCILE, "op", "note"));
        verify(processingService, never()).claimManualReconciliation(any(), any(), any());
    }

    @Test
    void rejectsWhenPaymentIsAlreadyClaimed() {
        when(processingService.claimManualReconciliation(PAYMENT_ID, "op", "note"))
                .thenReturn(Optional.empty());

        assertThrows(ManualReconciliationConflictException.class,
                () -> service.reconcile(PAYMENT_ID, ManualReconciliationMode.RECONCILE, "op", "note"));
    }

    @Test
    void lookupOnlyDoesNotClaimPaymentAndReturnsLookupOutcome() {
        when(recoveryService.lookup(attempt, "manual"))
                .thenReturn(PaymentLookupResult.found(approved));

        ManualReconciliationResult result =
                service.reconcile(PAYMENT_ID, ManualReconciliationMode.LOOKUP_ONLY, "op", "note");

        assertEquals("LOOKUP_FOUND", result.outcome());
        verify(processingService, never()).claimManualReconciliation(any(), any(), any());
        verify(processingService, never()).complete(any(), any());
    }

    @Test
    void lookupOnlyReturnsErrorWhenGatewayFails() {
        when(recoveryService.lookup(attempt, "manual"))
                .thenThrow(new TransientPaymentGatewayException("temporary"));

        ManualReconciliationResult result =
                service.reconcile(PAYMENT_ID, ManualReconciliationMode.LOOKUP_ONLY, "op", "note");

        assertEquals("LOOKUP_ERROR", result.outcome());
    }

    @Test
    void lookupOnlyReportsUnknownWhenGatewayHasNoStatus() {
        when(recoveryService.lookup(attempt, "manual")).thenReturn(null);

        ManualReconciliationResult result =
                service.reconcile(PAYMENT_ID, ManualReconciliationMode.LOOKUP_ONLY, "op", "note");

        assertEquals("LOOKUP_UNKNOWN", result.outcome());
    }

    @Test
    void nullModeDefaultsToReconcileAndFailsPaymentWhenNoChargeExists() {
        when(recoveryService.lookup(attempt, "manual"))
                .thenReturn(PaymentLookupResult.notFound());
        when(paymentRepository.findManualEntry(PAYMENT_ID))
                .thenReturn(Optional.of(entry(PaymentStatus.FAILED)));

        ManualReconciliationResult result = service.reconcile(PAYMENT_ID, null, "op", "note");

        assertEquals("COMPLETED_FAILED", result.outcome());
        verify(processingService).failReconciliation(
                attempt,
                "Payment gateway confirmed no charge for the idempotency key"
        );
        assertEquals(1.0, meterRegistry.find("payments.manual.reconciliation.resolved")
                .tag("result", "completed_failed").counter().count());
    }

    @Test
    void reconcileCompletesWhenChargeIsFound() {
        when(recoveryService.lookup(attempt, "manual"))
                .thenReturn(PaymentLookupResult.found(declined));
        when(paymentRepository.findManualEntry(PAYMENT_ID))
                .thenReturn(Optional.of(entry(PaymentStatus.DECLINED)));

        ManualReconciliationResult result = service.reconcile(
                PAYMENT_ID, ManualReconciliationMode.RECONCILE, "op", "note");

        assertEquals("COMPLETED_DECLINED", result.outcome());
        verify(processingService).complete(attempt, declined);
    }

    @Test
    void lookupAndRetryIsRejectedAfterPaymentTimeout() {
        when(paymentRepository.hasTimedOutResult(PAYMENT_ID)).thenReturn(true);

        assertThrows(
                ManualReconciliationConflictException.class,
                () -> service.reconcile(PAYMENT_ID, ManualReconciliationMode.LOOKUP_AND_RETRY, "op", "note")
        );
        verify(processingService, never()).claimManualReconciliation(any(), any(), any());
    }

    @Test
    void lookupAndRetryChargesWhenThereIsNoStoredChargeAndPaymentIsEligible() {
        when(recoveryService.lookup(attempt, "manual"))
                .thenReturn(PaymentLookupResult.notFound());
        when(processingService.validateBeforeCharge(attempt)).thenReturn(null);
        when(recoveryService.charge(attempt)).thenReturn(approved);

        ManualReconciliationResult result = service.reconcile(
                PAYMENT_ID, ManualReconciliationMode.LOOKUP_AND_RETRY, "op", "note");

        assertEquals("CHARGE_APPROVED", result.outcome());
        verify(processingService).complete(attempt, approved);
    }

    @Test
    void lookupAndRetryKeepsPaymentManualWhenItBecomesIneligible() {
        when(recoveryService.lookup(attempt, "manual"))
                .thenReturn(PaymentLookupResult.notFound());
        when(processingService.validateBeforeCharge(attempt))
                .thenReturn("Payment method is no longer active for customer");

        ManualReconciliationResult result = service.reconcile(
                PAYMENT_ID, ManualReconciliationMode.LOOKUP_AND_RETRY, "op", "note");

        assertEquals("STILL_MANUAL", result.outcome());
        verify(processingService).markManualReconciliationRequired(
                attempt, "Payment method is no longer active for customer");
        verify(recoveryService, never()).charge(any());
    }

    @Test
    void keepsPaymentManualWhenFoundChargeHasNoOutcome() {
        when(recoveryService.lookup(attempt, "manual"))
                .thenReturn(PaymentLookupResult.found(null));

        ManualReconciliationResult result = service.reconcile(
                PAYMENT_ID, ManualReconciliationMode.RECONCILE, "op", "note");

        assertEquals("STILL_MANUAL", result.outcome());
        verify(processingService).markManualReconciliationRequired(
                attempt, "Payment gateway found a charge without an outcome");
    }

    @Test
    void keepsPaymentManualWhenGatewayOutcomeIsUnknown() {
        when(recoveryService.lookup(attempt, "manual"))
                .thenReturn(PaymentLookupResult.unknown());

        ManualReconciliationResult result = service.reconcile(
                PAYMENT_ID, ManualReconciliationMode.RECONCILE, "op", "note");

        assertEquals("STILL_MANUAL", result.outcome());
        verify(processingService).markManualReconciliationRequired(
                attempt, "Payment gateway could not determine the charge outcome");
    }

    @Test
    void keepsPaymentManualWhenGatewayLookupThrows() {
        when(recoveryService.lookup(attempt, "manual"))
                .thenThrow(new TransientPaymentGatewayException("temporary"));

        ManualReconciliationResult result = service.reconcile(
                PAYMENT_ID, ManualReconciliationMode.RECONCILE, "op", "note");

        assertEquals("STILL_MANUAL", result.outcome());
        verify(processingService).markManualReconciliationRequired(attempt, "temporary");
    }

    @Test
    void keepsPaymentManualWhenLookupReturnsNoStatus() {
        when(recoveryService.lookup(attempt, "manual")).thenReturn(null);

        ManualReconciliationResult result = service.reconcile(
                PAYMENT_ID, ManualReconciliationMode.RECONCILE, "op", "note");

        assertEquals("STILL_MANUAL", result.outcome());
        verify(processingService).markManualReconciliationRequired(
                attempt, "Payment gateway returned no lookup status");
    }

    @Test
    void doesNotFailWhenReturningPaymentToManualFails() {
        when(recoveryService.lookup(attempt, "manual"))
                .thenReturn(PaymentLookupResult.unknown());
        doThrow(new IllegalStateException("already resolved"))
                .when(processingService).markManualReconciliationRequired(any(), anyString());

        ManualReconciliationResult result = service.reconcile(
                PAYMENT_ID, ManualReconciliationMode.RECONCILE, "op", "note");

        assertEquals("STILL_MANUAL", result.outcome());
    }

    @Test
    void throwsWhenManualEntryDisappearsWhileBuildingResult() {
        when(paymentRepository.findManualEntry(PAYMENT_ID)).thenReturn(Optional.empty());
        when(recoveryService.lookup(attempt, "manual"))
                .thenReturn(PaymentLookupResult.unknown());

        assertThrows(PaymentNotFoundException.class, () -> service.reconcile(
                PAYMENT_ID, ManualReconciliationMode.RECONCILE, "op", "note"));
    }

    @Test
    void queueMapsRepositoryEntries() {
        when(paymentRepository.findManualReconciliationQueue(25))
                .thenReturn(List.of(entry(PaymentStatus.MANUAL_RECONCILIATION_REQUIRED)));

        List<ManualReconciliationQueueItem> queue = service.queue(25);

        assertEquals(1, queue.size());
        assertEquals(PAYMENT_ID, queue.getFirst().paymentId());
        assertEquals("MANUAL_RECONCILIATION_REQUIRED", queue.getFirst().status());
    }

    private PaymentAttempt attempt() {
        return new PaymentAttempt(
                PAYMENT_ID,
                ORDER_ID,
                CUSTOMER_ID,
                new BigDecimal("42.50"),
                "USD",
                "payment:1",
                2,
                "gateway down",
                UUID.randomUUID().toString(),
                "pm_token",
                UUID.randomUUID().toString(),
                "nti_1",
                "UNSCHEDULED"
        );
    }

    private ManualReconciliationEntry entry(PaymentStatus status) {
        return new ManualReconciliationEntry(
                PAYMENT_ID,
                ORDER_ID,
                CUSTOMER_ID,
                new BigDecimal("42.50"),
                "USD",
                status,
                2,
                10,
                1,
                Instant.now(),
                "gateway down",
                Instant.now()
        );
    }
}
