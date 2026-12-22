package com.example.payment.application;

import com.example.payment.domain.MandateStatus;
import com.example.payment.domain.MandateType;
import com.example.payment.domain.PaymentAttempt;
import com.example.payment.domain.PaymentMandate;
import com.example.payment.domain.PaymentMethodStatus;
import com.example.payment.domain.PaymentStatus;
import com.example.payment.domain.RetryPolicy;
import com.example.payment.domain.SavedPaymentMethod;
import com.example.payment.gateway.PaymentGatewayResult;
import com.example.payment.outbox.PaymentResultOutboxRepository;
import com.example.payment.repository.PaymentMandateRepository;
import com.example.payment.repository.PaymentMethodRepository;
import com.example.payment.repository.PaymentRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentProcessingServiceTest {

    private static final UUID PAYMENT_ID = UUID.randomUUID();
    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID METHOD_ID = UUID.randomUUID();
    private static final UUID MANDATE_ID = UUID.randomUUID();
    private static final int MAX_ATTEMPTS = 10;
    private static final Duration LEASE = Duration.ofMinutes(2);
    private static final Duration BUDGET = Duration.ofSeconds(20);
    private static final int BATCH = 20;

    private final PaymentRepository paymentRepository = mock(PaymentRepository.class);
    private final PaymentMethodRepository paymentMethodRepository = mock(PaymentMethodRepository.class);
    private final PaymentMandateRepository paymentMandateRepository = mock(PaymentMandateRepository.class);
    private final PaymentResultOutboxRepository outboxRepository = mock(PaymentResultOutboxRepository.class);
    private final PaymentResultFactory resultFactory = mock(PaymentResultFactory.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final RetryPolicy retryPolicy = new RetryPolicy(Duration.ofSeconds(5), Duration.ofMinutes(1));
    private final RetryPolicy reconciliationRetryPolicy =
            new RetryPolicy(Duration.ofSeconds(10), Duration.ofMinutes(1));

    @Test
    void rejectsInvalidConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> service(0, 10, LEASE, BUDGET, BATCH));
        assertThrows(IllegalArgumentException.class, () -> service(10, 0, LEASE, BUDGET, BATCH));
        assertThrows(IllegalArgumentException.class, () -> service(10, 10, Duration.ZERO, BUDGET, BATCH));
        assertThrows(IllegalArgumentException.class, () -> service(10, 10, LEASE, Duration.ZERO, BATCH));
        assertThrows(IllegalArgumentException.class, () -> service(10, 10, LEASE, BUDGET, 0));
    }

    @Test
    void acceptsChargeWhenMethodTokenAndMandateStillMatch() {
        when(paymentMethodRepository.findByIdAndCustomerId(METHOD_ID, CUSTOMER_ID))
                .thenReturn(Optional.of(method(PaymentMethodStatus.ACTIVE, "pm_token")));
        when(paymentMandateRepository.findActiveByPaymentMethodId(METHOD_ID))
                .thenReturn(Optional.of(activeMandate()));

        assertNull(service().validateBeforeCharge(attempt(1)));
    }

    @Test
    void rejectsExpiredCardBeforeCharge() {
        SavedPaymentMethod expired = new SavedPaymentMethod(
                METHOD_ID,
                CUSTOMER_ID,
                "MOCK_PSP",
                CUSTOMER_ID.toString(),
                "pm_token",
                "PSP_TOKEN",
                "visa",
                "4242",
                1,
                2000,
                null,
                null,
                "fp",
                PaymentMethodStatus.ACTIVE,
                null,
                "setup:key",
                true,
                Instant.now(),
                null,
                null
        );
        when(paymentMethodRepository.findByIdAndCustomerId(METHOD_ID, CUSTOMER_ID))
                .thenReturn(Optional.of(expired));

        assertEquals("Payment card is expired", service().validateBeforeCharge(attempt(1)));
    }

    @Test
    void rejectsMissingMethodOrCustomer() {
        assertEquals(
                "Payment method or customer is missing",
                service().validateBeforeCharge(attempt(1, null, "pm_token", MANDATE_ID.toString(),
                        "provider_mandate", Instant.now().plusSeconds(60)))
        );
        assertEquals(
                "Payment method or customer is missing",
                service().validateBeforeCharge(attempt(1, METHOD_ID.toString(), "pm_token", MANDATE_ID.toString(),
                        "provider_mandate", Instant.now().plusSeconds(60), null))
        );
    }

    @Test
    void rejectsMalformedMethodOrMandateReference() {
        assertEquals(
                "Payment method or mandate reference is invalid",
                service().validateBeforeCharge(attempt(1, "not-a-uuid", "pm_token", MANDATE_ID.toString(),
                        "provider_mandate", Instant.now().plusSeconds(60)))
        );
        assertEquals(
                "Payment method or mandate reference is invalid",
                service().validateBeforeCharge(attempt(1, METHOD_ID.toString(), "pm_token", null,
                        "provider_mandate", Instant.now().plusSeconds(60)))
        );
    }

    @Test
    void rejectsMethodThatIsMissingInactiveOrTokenChanged() {
        assertIneligible("Payment method is no longer active for customer", null);
        assertIneligible("Payment method is no longer active for customer",
                method(PaymentMethodStatus.PENDING, "pm_token"));
        assertIneligible("Payment method token changed after payment creation",
                method(PaymentMethodStatus.ACTIVE, "other_token"));
    }

    @Test
    void rejectsMissingProviderMandateOrProviderMandateChange() {
        when(paymentMethodRepository.findByIdAndCustomerId(METHOD_ID, CUSTOMER_ID))
                .thenReturn(Optional.of(method(PaymentMethodStatus.ACTIVE, "pm_token")));

        assertEquals(
                "Provider mandate id is missing",
                service().validateBeforeCharge(attempt(1, METHOD_ID.toString(), "pm_token",
                        MANDATE_ID.toString(), "  ", Instant.now().plusSeconds(60)))
        );

        when(paymentMandateRepository.findActiveByPaymentMethodId(METHOD_ID))
                .thenReturn(Optional.of(activeMandate()));
        assertEquals(
                "Provider mandate id changed after payment creation",
                service().validateBeforeCharge(attempt(1, METHOD_ID.toString(), "pm_token",
                        MANDATE_ID.toString(), "other_mandate", Instant.now().plusSeconds(60)))
        );
    }

    @Test
    void rejectsMissingMandateOrDifferentMandateId() {
        when(paymentMethodRepository.findByIdAndCustomerId(METHOD_ID, CUSTOMER_ID))
                .thenReturn(Optional.of(method(PaymentMethodStatus.ACTIVE, "pm_token")));
        when(paymentMandateRepository.findActiveByPaymentMethodId(METHOD_ID)).thenReturn(Optional.empty());
        assertEquals(
                "Payment mandate is no longer active",
                service().validateBeforeCharge(attempt(1))
        );

        PaymentMandate otherMandate = mandate(UUID.randomUUID(), MandateStatus.ACTIVE, MandateType.UNSCHEDULED,
                "provider_mandate", "nti", null, "USD", null, null, null);
        when(paymentMandateRepository.findActiveByPaymentMethodId(METHOD_ID))
                .thenReturn(Optional.of(otherMandate));
        assertEquals(
                "Payment mandate is no longer active",
                service().validateBeforeCharge(attempt(1))
        );
    }

    @Test
    void returnsMandateRuleViolation() {
        when(paymentMethodRepository.findByIdAndCustomerId(METHOD_ID, CUSTOMER_ID))
                .thenReturn(Optional.of(method(PaymentMethodStatus.ACTIVE, "pm_token")));
        PaymentMandate weeklyMandate = mandate(MANDATE_ID, MandateStatus.ACTIVE, MandateType.UNSCHEDULED,
                "provider_mandate", "nti", null, "USD", "WEEKLY", null, null);
        when(paymentMandateRepository.findActiveByPaymentMethodId(METHOD_ID))
                .thenReturn(Optional.of(weeklyMandate));

        assertEquals(
                "Frequency is not supported for UNSCHEDULED mandates",
                service().validateBeforeCharge(attempt(1))
        );
    }

    @Test
    void completesApprovedPaymentAndEnqueuesSucceededEvent() {
        PaymentAttempt attempt = attempt(1);
        PaymentGatewayResult result = new PaymentGatewayResult(PaymentGatewayResult.Status.APPROVED, "gateway-1");
        when(paymentRepository.markCompleted(PAYMENT_ID, PaymentStatus.SUCCEEDED, result, null)).thenReturn(1);

        service().complete(attempt, result);

        verify(paymentMethodRepository).markLastUsed(METHOD_ID);
        verify(resultFactory).create(attempt, PaymentStatus.SUCCEEDED, "gateway-1", null);
        verify(outboxRepository).enqueue(any());
        assertEquals(1.0, meterRegistry.find("payments.processing.completed")
                .tag("status", "SUCCEEDED").counter().count());
    }

    @Test
    void completesDeclinedPaymentWithDeclineCodeAsFailureReason() {
        PaymentAttempt attempt = attempt(1);
        PaymentGatewayResult result = new PaymentGatewayResult(
                PaymentGatewayResult.Status.DECLINED, null, null, null, "insufficient_funds", null, null, null);
        when(paymentRepository.markCompleted(PAYMENT_ID, PaymentStatus.DECLINED, result, null)).thenReturn(1);

        service().complete(attempt, result);

        verify(paymentMethodRepository, never()).markLastUsed(any());
        verify(resultFactory).create(
                attempt,
                PaymentStatus.DECLINED,
                null,
                "Payment declined: insufficient_funds"
        );
    }

    @Test
    void completesDeclinedPaymentWithGenericReasonWhenDeclineCodeIsMissing() {
        PaymentAttempt attempt = attempt(1);
        PaymentGatewayResult result = new PaymentGatewayResult(PaymentGatewayResult.Status.DECLINED, null);
        when(paymentRepository.markCompleted(PAYMENT_ID, PaymentStatus.DECLINED, result, null)).thenReturn(1);

        service().complete(attempt, result);

        verify(resultFactory).create(attempt, PaymentStatus.DECLINED, null, "Payment declined by gateway");
    }

    @Test
    void throwsWhenPaymentIsNoLongerClaimedForCompletion() {
        PaymentAttempt attempt = attempt(1);
        PaymentGatewayResult result = new PaymentGatewayResult(PaymentGatewayResult.Status.APPROVED, "gateway-1");
        when(paymentRepository.markCompleted(PAYMENT_ID, PaymentStatus.SUCCEEDED, result, null)).thenReturn(0);

        assertThrows(IllegalStateException.class, () -> service().complete(attempt, result));

        verify(outboxRepository, never()).enqueue(any());
    }

    @Test
    void doesNotFailCompletionWhenMarkLastUsedFails() {
        PaymentAttempt attempt = attempt(1);
        PaymentGatewayResult result = new PaymentGatewayResult(PaymentGatewayResult.Status.APPROVED, "gateway-1");
        when(paymentRepository.markCompleted(PAYMENT_ID, PaymentStatus.SUCCEEDED, result, null)).thenReturn(1);
        when(paymentMethodRepository.markLastUsed(METHOD_ID)).thenThrow(new RuntimeException("metadata down"));

        service().complete(attempt, result);

        verify(outboxRepository).enqueue(any());
    }

    @Test
    void skipsLastUsedUpdateWhenAttemptHasNoPaymentMethod() {
        PaymentAttempt attempt = attempt(1, null, null, null, null, Instant.now().plusSeconds(60));
        PaymentGatewayResult result = new PaymentGatewayResult(PaymentGatewayResult.Status.APPROVED, "gateway-1");
        when(paymentRepository.markCompleted(PAYMENT_ID, PaymentStatus.SUCCEEDED, result, null)).thenReturn(1);

        service().complete(attempt, result);

        verify(paymentMethodRepository, never()).markLastUsed(any());
        verify(outboxRepository).enqueue(any());
    }

    @Test
    void schedulesRetryWhileBudgetRemains() {
        PaymentAttempt attempt = attempt(1, METHOD_ID.toString(), "pm_token", MANDATE_ID.toString(),
                "provider_mandate", Instant.now().plusSeconds(3600));
        when(paymentRepository.scheduleRetry(eq(PAYMENT_ID), any(Instant.class), eq("gateway down"), any()))
                .thenReturn(1);

        boolean reconciliationRequired = service().retry(attempt, "gateway down");

        assertFalse(reconciliationRequired);
        verify(paymentRepository, never()).requireReconciliation(any(), any(), any());
        assertEquals(1.0, meterRegistry.find("payments.retry.scheduled").counter().count());
    }

    @Test
    void requiresReconciliationWhenAttemptLimitIsReached() {
        PaymentAttempt attempt = attempt(MAX_ATTEMPTS);
        when(paymentRepository.requireReconciliation(PAYMENT_ID, "gateway down", null)).thenReturn(1);

        boolean reconciliationRequired = service().retry(attempt, "gateway down");

        assertTrue(reconciliationRequired);
        verify(paymentRepository, never()).scheduleRetry(any(), any(), any(), any());
    }

    @Test
    void requiresReconciliationWhenNextRetryCouldOutliveChargeDeadline() {
        PaymentAttempt attempt = attempt(1, METHOD_ID.toString(), "pm_token", MANDATE_ID.toString(),
                "provider_mandate", Instant.now().plusSeconds(20));
        when(paymentRepository.requireReconciliation(PAYMENT_ID, "gateway down", null)).thenReturn(1);

        assertTrue(service().retry(attempt, "gateway down"));
        verify(paymentRepository, never()).scheduleRetry(any(), any(), any(), any());
    }

    @Test
    void throwsWhenRetryCannotUpdateThePayment() {
        PaymentAttempt attempt = attempt(1);
        when(paymentRepository.scheduleRetry(any(), any(), any(), any())).thenReturn(0);

        assertThrows(IllegalStateException.class, () -> service().retry(attempt, "gateway down"));
    }

    @Test
    void schedulesRetryWhenChargeDeadlineOverflowsTheBudgetCheck() {
        PaymentAttempt attempt = attempt(1);
        when(paymentRepository.scheduleRetry(eq(PAYMENT_ID), any(Instant.class), eq("gateway down"), any()))
                .thenReturn(1);
        PaymentProcessingService overflowingService = service(
                MAX_ATTEMPTS,
                MAX_ATTEMPTS,
                LEASE,
                Duration.ofSeconds(Long.MAX_VALUE / 2),
                BATCH
        );

        assertFalse(overflowingService.retry(attempt, "gateway down"));

        verify(paymentRepository).scheduleRetry(eq(PAYMENT_ID), any(Instant.class), eq("gateway down"), any());
        verify(paymentRepository, never()).requireReconciliation(any(), any(), any());
    }

    @Test
    void requireReconciliationMarksPaymentAndIncrementsMetric() {
        PaymentAttempt attempt = attempt(1);
        when(paymentRepository.requireReconciliation(PAYMENT_ID, "ambiguous", null)).thenReturn(1);

        service().requireReconciliation(attempt, "ambiguous");

        assertEquals(1.0, meterRegistry.find("payments.processing.reconciliation_required")
                .tag("reason", "reconciliation_required").counter().count());
    }

    @Test
    void throwsWhenReconciliationCannotBeRequired() {
        PaymentAttempt attempt = attempt(1);
        when(paymentRepository.requireReconciliation(PAYMENT_ID, "ambiguous", null)).thenReturn(0);

        assertThrows(IllegalStateException.class,
                () -> service().requireReconciliation(attempt, "ambiguous"));
    }

    @Test
    void claimsDuePaymentsAndReportsReconciliationMoves() {
        when(paymentRepository.moveExpiredPaymentsToReconciliation(MAX_ATTEMPTS, LEASE, BUDGET)).thenReturn(2);
        when(paymentRepository.claimDuePayments(MAX_ATTEMPTS, LEASE, BUDGET, BATCH))
                .thenReturn(List.of(attempt(1)));

        List<PaymentAttempt> claimed = service().claimDuePayments();

        assertEquals(1, claimed.size());
        assertEquals(2.0, meterRegistry.find("payments.processing.reconciliation_required")
                .tag("reason", "deadline_or_attempt_limit").counter().count());
        assertEquals(1.0, meterRegistry.find("payments.processing.claimed").counter().count());
    }

    @Test
    void claimsDueReconciliationAndReportsExhaustedAttempts() {
        PaymentAttempt moved = attempt(1);
        when(paymentRepository.moveExhaustedReconciliationToManual(MAX_ATTEMPTS))
                .thenReturn(List.of(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID()
                ));
        when(paymentRepository.findAttemptById(any())).thenReturn(Optional.of(moved));
        when(paymentRepository.claimDueReconciliation(BATCH, LEASE)).thenReturn(List.of(attempt(1)));

        List<PaymentAttempt> claimed = service().claimDueReconciliation();

        assertEquals(1, claimed.size());
        assertEquals(3.0, meterRegistry.find("payments.manual.reconciliation.required")
                .tag("reason", "reconciliation_attempts_exhausted").counter().count());
        assertEquals(3.0, meterRegistry.find("payments.auto.reconciliation.exhausted").counter().count());
        verify(resultFactory, times(3)).createTimedOut(eq(moved), any());
        verify(outboxRepository, times(3)).enqueue(any());
    }

    @Test
    void skipsTerminalOutboxWhenTimeoutEventAlreadyExists() {
        PaymentAttempt attempt = attempt(1);
        PaymentGatewayResult result = new PaymentGatewayResult(
                PaymentGatewayResult.Status.APPROVED, "gateway-1");
        when(paymentRepository.markCompleted(PAYMENT_ID, PaymentStatus.SUCCEEDED, result, null))
                .thenReturn(1);
        when(outboxRepository.existsByPaymentId(PAYMENT_ID)).thenReturn(true);

        service().complete(attempt, result);

        verify(outboxRepository, never()).enqueue(any());
        verify(resultFactory, never()).create(any(), any(), any(), any());
    }

    @Test
    void countsManualClaimOnlyWhenItSucceeds() {
        PaymentAttempt attempt = attempt(1);
        when(paymentRepository.claimManualReconciliation(PAYMENT_ID, "op", "note"))
                .thenReturn(Optional.of(attempt));

        assertTrue(service().claimManualReconciliation(PAYMENT_ID, "op", "note").isPresent());
        assertEquals(1.0, meterRegistry.find("payments.manual.reconciliation.attempts").counter().count());

        when(paymentRepository.claimManualReconciliation(PAYMENT_ID, "op", "note"))
                .thenReturn(Optional.empty());
        assertTrue(service().claimManualReconciliation(PAYMENT_ID, "op", "note").isEmpty());
        assertEquals(1.0, meterRegistry.find("payments.manual.reconciliation.attempts").counter().count());
    }

    @Test
    void marksManualReconciliationRequired() {
        PaymentAttempt attempt = attempt(1);
        when(paymentRepository.markManualReconciliationRequired(PAYMENT_ID, "unresolved", null)).thenReturn(1);

        service().markManualReconciliationRequired(attempt, "unresolved");

        assertEquals(1.0, meterRegistry.find("payments.manual.reconciliation.required")
                .tag("reason", "manual_retry").counter().count());
    }

    @Test
    void throwsWhenManualReconciliationCannotBeMarked() {
        PaymentAttempt attempt = attempt(1);
        when(paymentRepository.markManualReconciliationRequired(PAYMENT_ID, "unresolved", null)).thenReturn(0);

        assertThrows(IllegalStateException.class,
                () -> service().markManualReconciliationRequired(attempt, "unresolved"));
    }

    @Test
    void defersReconciliationAndSchedulesNextAttempt() {
        PaymentAttempt attempt = attempt(1);
        when(paymentRepository.deferReconciliationOrManual(
                eq(PAYMENT_ID), any(Instant.class), eq("unknown"), eq(MAX_ATTEMPTS), any()))
                .thenReturn(Optional.of(PaymentStatus.RECONCILIATION_REQUIRED));

        service().deferReconciliation(attempt, "unknown");

        verify(paymentRepository).deferReconciliationOrManual(
                eq(PAYMENT_ID), any(Instant.class), eq("unknown"), eq(MAX_ATTEMPTS), any());
        assertEquals(1.0, meterRegistry.find("payments.reconciliation.retry_scheduled").counter().count());
    }

    @Test
    void defersReconciliationIntoManualWhenAttemptsAreExhausted() {
        PaymentAttempt attempt = attempt(1);
        when(paymentRepository.deferReconciliationOrManual(
                eq(PAYMENT_ID), any(Instant.class), eq("unknown"), eq(MAX_ATTEMPTS), any()))
                .thenReturn(Optional.of(PaymentStatus.MANUAL_RECONCILIATION_REQUIRED));

        service().deferReconciliation(attempt, "unknown");

        assertEquals(1.0, meterRegistry.find("payments.manual.reconciliation.required")
                .tag("reason", "reconciliation_attempts_exhausted").counter().count());
        assertEquals(1.0, meterRegistry.find("payments.auto.reconciliation.exhausted").counter().count());
        verify(resultFactory).createTimedOut(attempt, "unknown");
        verify(outboxRepository).enqueue(any());
    }

    @Test
    void throwsWhenDeferredReconciliationIsNoLongerClaimed() {
        PaymentAttempt attempt = attempt(1);
        when(paymentRepository.deferReconciliationOrManual(
                eq(PAYMENT_ID), any(Instant.class), eq("unknown"), eq(MAX_ATTEMPTS), any()))
                .thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class,
                () -> service().deferReconciliation(attempt, "unknown"));
    }

    @Test
    void failsPaymentAndEnqueuesFailureEvent() {
        PaymentAttempt attempt = attempt(1);
        when(paymentRepository.markFailed(PAYMENT_ID, "permanent", null)).thenReturn(1);

        service().fail(attempt, "permanent");

        verify(resultFactory).create(attempt, PaymentStatus.FAILED, null, "permanent");
        verify(outboxRepository).enqueue(any());
        assertEquals(1.0, meterRegistry.find("payments.processing.failed")
                .tag("reason", "permanent_error").counter().count());
    }

    @Test
    void failReconciliationEnqueuesFailureEventForConfirmedAbsence() {
        PaymentAttempt attempt = attempt(1);
        when(paymentRepository.markFailed(PAYMENT_ID, "no charge", null)).thenReturn(1);

        service().failReconciliation(attempt, "no charge");

        verify(resultFactory).create(attempt, PaymentStatus.FAILED, null, "no charge");
        verify(outboxRepository).enqueue(any());
        assertEquals(1.0, meterRegistry.find("payments.processing.failed")
                .tag("reason", "reconciliation_confirmed_no_charge").counter().count());
    }

    @Test
    void throwsWhenPaymentCannotBeMarkedFailed() {
        PaymentAttempt attempt = attempt(1);
        when(paymentRepository.markFailed(PAYMENT_ID, "permanent", null)).thenReturn(0);

        assertThrows(IllegalStateException.class, () -> service().fail(attempt, "permanent"));
    }

    private void assertIneligible(String expected, SavedPaymentMethod method) {
        when(paymentMethodRepository.findByIdAndCustomerId(METHOD_ID, CUSTOMER_ID))
                .thenReturn(Optional.ofNullable(method));
        assertEquals(expected, service().validateBeforeCharge(attempt(1)));
    }

    private PaymentProcessingService service() {
        return service(MAX_ATTEMPTS, MAX_ATTEMPTS, LEASE, BUDGET, BATCH);
    }

    private PaymentProcessingService service(
            int maxAttempts,
            int reconciliationMaxAttempts,
            Duration lease,
            Duration budget,
            int batchSize
    ) {
        return new PaymentProcessingService(
                paymentRepository,
                paymentMethodRepository,
                paymentMandateRepository,
                outboxRepository,
                resultFactory,
                retryPolicy,
                reconciliationRetryPolicy,
                meterRegistry,
                maxAttempts,
                reconciliationMaxAttempts,
                lease,
                budget,
                batchSize
        );
    }

    private PaymentAttempt attempt(int attemptCount) {
        return attempt(attemptCount, METHOD_ID.toString(), "pm_token", MANDATE_ID.toString(),
                "provider_mandate", Instant.now().plusSeconds(3600));
    }

    private PaymentAttempt attempt(
            int attemptCount,
            String paymentMethodId,
            String paymentMethodToken,
            String mandateId,
            String providerMandateId,
            Instant chargeDeadline
    ) {
        return attempt(attemptCount, paymentMethodId, paymentMethodToken, mandateId,
                providerMandateId, chargeDeadline, CUSTOMER_ID);
    }

    private PaymentAttempt attempt(
            int attemptCount,
            String paymentMethodId,
            String paymentMethodToken,
            String mandateId,
            String providerMandateId,
            Instant chargeDeadline,
            UUID customerId
    ) {
        return new PaymentAttempt(
                PAYMENT_ID,
                ORDER_ID,
                customerId,
                new BigDecimal("42.50"),
                "USD",
                "payment:1",
                attemptCount,
                null,
                paymentMethodId,
                paymentMethodToken,
                mandateId,
                providerMandateId,
                "nti_initial",
                "UNSCHEDULED",
                chargeDeadline,
                0
        );
    }

    private SavedPaymentMethod method(PaymentMethodStatus status, String providerToken) {
        return new SavedPaymentMethod(
                METHOD_ID,
                CUSTOMER_ID,
                "MOCK_PSP",
                CUSTOMER_ID.toString(),
                providerToken,
                "PSP_TOKEN",
                "visa",
                "4242",
                12,
                2030,
                null,
                null,
                "fp",
                status,
                null,
                "setup:key",
                true,
                Instant.now(),
                null,
                null
        );
    }

    private PaymentMandate activeMandate() {
        return mandate(MANDATE_ID, MandateStatus.ACTIVE, MandateType.UNSCHEDULED,
                "provider_mandate", "nti_initial", null, "USD", null, null, null);
    }

    private PaymentMandate mandate(
            UUID mandateId,
            MandateStatus status,
            MandateType type,
            String providerMandateId,
            String networkTransactionId,
            Long maxAmountMinor,
            String currency,
            String frequency,
            Instant nextChargeAt,
            Instant expiresAt
    ) {
        return new PaymentMandate(
                mandateId,
                METHOD_ID,
                providerMandateId,
                type,
                status,
                Instant.now(),
                null,
                null,
                "2026-12",
                networkTransactionId,
                "NOT_REQUIRED",
                maxAmountMinor,
                currency,
                frequency,
                nextChargeAt,
                expiresAt,
                null,
                Instant.now()
        );
    }
}
