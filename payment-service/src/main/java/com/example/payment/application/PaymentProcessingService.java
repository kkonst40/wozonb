package com.example.payment.application;

import com.example.payment.domain.CardExpiry;
import com.example.payment.domain.PaymentAttempt;
import com.example.payment.domain.PaymentMandate;
import com.example.payment.domain.PaymentMandateRules;
import com.example.payment.domain.PaymentMethodStatus;
import com.example.payment.domain.PaymentStatus;
import com.example.payment.domain.RetryPolicy;
import com.example.payment.gateway.PaymentGatewayResult;
import com.example.payment.outbox.PaymentResultOutboxRepository;
import com.example.payment.repository.PaymentMethodRepository;
import com.example.payment.repository.PaymentMandateRepository;
import com.example.payment.repository.PaymentRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.DateTimeException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentProcessingService {

    private static final String REASON_PERMANENT_ERROR = "permanent_error";
    private static final String REASON_RECONCILIATION_REQUIRED = "reconciliation_required";
    private static final String REASON_RECONCILIATION_EXHAUSTED = "reconciliation_attempts_exhausted";
    private static final String REASON_MANUAL_RETRY = "manual_retry";

    private final PaymentRepository paymentRepository;
    private final PaymentMethodRepository paymentMethodRepository;
    private final PaymentMandateRepository paymentMandateRepository;
    private final PaymentResultOutboxRepository outboxRepository;
    private final PaymentResultFactory resultFactory;
    private final RetryPolicy retryPolicy;
    private final RetryPolicy reconciliationRetryPolicy;
    private final MeterRegistry meterRegistry;
    private final int maxAttempts;
    private final int reconciliationMaxAttempts;
    private final Duration processingLease;
    private final Duration gatewayAttemptBudget;
    private final int batchSize;

    public PaymentProcessingService(
            PaymentRepository paymentRepository,
            PaymentMethodRepository paymentMethodRepository,
            PaymentMandateRepository paymentMandateRepository,
            PaymentResultOutboxRepository outboxRepository,
            PaymentResultFactory resultFactory,
            @Qualifier("paymentRetryPolicy") RetryPolicy retryPolicy,
            @Qualifier("paymentReconciliationRetryPolicy") RetryPolicy reconciliationRetryPolicy,
            MeterRegistry meterRegistry,
            @Value("${app.retry.max-attempts:10}") int maxAttempts,
            @Value("${app.retry.reconciliation-max-attempts:10}") int reconciliationMaxAttempts,
            @Value("${app.retry.processing-lease:2m}") Duration processingLease,
            @Value("${app.retry.gateway-attempt-budget:20s}") Duration gatewayAttemptBudget,
            @Value("${app.retry.batch-size:20}") int batchSize
    ) {
        if (maxAttempts < 1
                || reconciliationMaxAttempts < 1
                || processingLease.isNegative() || processingLease.isZero()
                || gatewayAttemptBudget.isNegative() || gatewayAttemptBudget.isZero()
                || batchSize < 1) {
            throw new IllegalArgumentException("Invalid payment processing configuration");
        }
        this.paymentRepository = paymentRepository;
        this.paymentMethodRepository = paymentMethodRepository;
        this.paymentMandateRepository = paymentMandateRepository;
        this.outboxRepository = outboxRepository;
        this.resultFactory = resultFactory;
        this.retryPolicy = retryPolicy;
        this.reconciliationRetryPolicy = reconciliationRetryPolicy;
        this.meterRegistry = meterRegistry;
        this.maxAttempts = maxAttempts;
        this.reconciliationMaxAttempts = reconciliationMaxAttempts;
        this.processingLease = processingLease;
        this.gatewayAttemptBudget = gatewayAttemptBudget;
        this.batchSize = batchSize;
    }

    @Transactional
    public List<PaymentAttempt> claimDuePayments() {
        int reconciliationRequired = paymentRepository.moveExpiredPaymentsToReconciliation(
                maxAttempts,
                processingLease,
                gatewayAttemptBudget
        );
        if (reconciliationRequired > 0) {
            meterRegistry.counter(
                            "payments.processing.reconciliation_required",
                            "reason", "deadline_or_attempt_limit"
                    )
                    .increment(reconciliationRequired);
        }

        List<PaymentAttempt> claimed =
                paymentRepository.claimDuePayments(
                        maxAttempts,
                        processingLease,
                        gatewayAttemptBudget,
                        batchSize
                );
        meterRegistry.counter("payments.processing.claimed").increment(claimed.size());
        return claimed;
    }

    @Transactional
    public List<PaymentAttempt> claimDueReconciliation() {
        List<UUID> manualRequired = paymentRepository.moveExhaustedReconciliationToManual(
                reconciliationMaxAttempts
        );
        for (UUID paymentId : manualRequired) {
            PaymentAttempt attempt = paymentRepository.findAttemptById(paymentId)
                    .orElseThrow(() -> new IllegalStateException(
                            "Payment disappeared after moving to manual reconciliation: " + paymentId
                    ));
            enqueueTimedOut(attempt, attempt.lastError());
        }
        if (!manualRequired.isEmpty()) {
            meterRegistry.counter(
                    "payments.manual.reconciliation.required",
                    "reason", REASON_RECONCILIATION_EXHAUSTED
            ).increment(manualRequired.size());
            meterRegistry.counter("payments.auto.reconciliation.exhausted")
                    .increment(manualRequired.size());
        }
        return paymentRepository.claimDueReconciliation(batchSize, processingLease);
    }

    @Transactional
    public Optional<PaymentAttempt> claimManualReconciliation(
            UUID paymentId,
            String operator,
            String note
    ) {
        Optional<PaymentAttempt> claimed = paymentRepository.claimManualReconciliation(
                paymentId,
                operator,
                note
        );
        claimed.ifPresent(attempt -> meterRegistry.counter(
                "payments.manual.reconciliation.attempts"
        ).increment());
        return claimed;
    }

    @Transactional
    public void markManualReconciliationRequired(PaymentAttempt attempt, String error) {
        requireUpdated(
                paymentRepository.markManualReconciliationRequired(
                        attempt.paymentId(),
                        error,
                        attempt.claimToken()
                ),
                attempt.paymentId()
        );
        meterRegistry.counter(
                "payments.manual.reconciliation.required",
                "reason", REASON_MANUAL_RETRY
        ).increment();
    }

    public String validateBeforeCharge(PaymentAttempt attempt) {
        if (attempt.paymentMethodId() == null || attempt.customerId() == null) {
            return "Payment method or customer is missing";
        }
        UUID methodId;
        UUID customerId;
        UUID mandateId;
        try {
            methodId = UUID.fromString(attempt.paymentMethodId());
            customerId = attempt.customerId();
            mandateId = UUID.fromString(attempt.mandateId());
        } catch (RuntimeException exception) {
            return "Payment method or mandate reference is invalid";
        }

        var method = paymentMethodRepository.findByIdAndCustomerId(methodId, customerId).orElse(null);
        if (method == null || method.status() != PaymentMethodStatus.ACTIVE) {
            return "Payment method is no longer active for customer";
        }
        if (CardExpiry.isExpired(method.expMonth(), method.expYear(), Instant.now())) {
            return "Payment card is expired";
        }
        if (!method.providerPaymentMethodId().equals(attempt.paymentMethodToken())) {
            return "Payment method token changed after payment creation";
        }
        if (attempt.providerMandateId() == null || attempt.providerMandateId().isBlank()) {
            return "Provider mandate id is missing";
        }

        PaymentMandate mandate = paymentMandateRepository.findActiveByPaymentMethodId(methodId).orElse(null);
        if (mandate == null || !mandate.id().equals(mandateId)) {
            return "Payment mandate is no longer active";
        }
        if (!Objects.equals(mandate.providerMandateId(), attempt.providerMandateId())) {
            return "Provider mandate id changed after payment creation";
        }
        return PaymentMandateRules.validateCharge(
                mandate,
                attempt.amount(),
                attempt.currency(),
                Instant.now()
        );
    }

    @Transactional
    public void complete(PaymentAttempt attempt, PaymentGatewayResult result) {
        PaymentStatus status = toPaymentStatus(result.status());
        requireUpdated(
                paymentRepository.markCompleted(
                        attempt.paymentId(),
                        status,
                        result,
                        attempt.claimToken()
                ),
                attempt.paymentId()
        );
        if (status == PaymentStatus.SUCCEEDED && attempt.paymentMethodId() != null) {
            try {
                paymentMethodRepository.markLastUsed(UUID.fromString(attempt.paymentMethodId()));
            } catch (Exception ignored) {
                // A metadata update must never prevent the payment result from being published.
            }
        }
        enqueueTerminalResult(
                attempt,
                status,
                result.gatewayReference(),
                failureReason(status, result)
        );
        meterRegistry.counter(
                "payments.processing.completed",
                "status", status.name()
        ).increment();
    }

    /**
     * @return {@code true} when charge retries stopped and read-only reconciliation is required
     */
    @Transactional
    public boolean retry(PaymentAttempt attempt, String error) {
        Instant nextAttemptAt = Instant.now().plus(retryPolicy.backoff(attempt.attemptCount()));
        boolean noChargeBudgetRemains;
        try {
            noChargeBudgetRemains = !nextAttemptAt.plus(gatewayAttemptBudget)
                    .isBefore(attempt.chargeDeadlineAt());
        } catch (DateTimeException exception) {
            noChargeBudgetRemains = false;
        }
        boolean reconciliationRequired = attempt.attemptCount() >= maxAttempts || noChargeBudgetRemains;
        int updated = reconciliationRequired
                ? paymentRepository.requireReconciliation(
                        attempt.paymentId(),
                        error,
                        attempt.claimToken()
                )
                : paymentRepository.scheduleRetry(
                        attempt.paymentId(),
                        nextAttemptAt,
                        error,
                        attempt.claimToken()
                );
        requireUpdated(updated, attempt.paymentId());
        if (reconciliationRequired) {
            meterRegistry.counter(
                    "payments.processing.reconciliation_required",
                    "reason", REASON_RECONCILIATION_REQUIRED
            ).increment();
        } else {
            meterRegistry.counter("payments.retry.scheduled").increment();
        }
        return reconciliationRequired;
    }

    @Transactional
    public void requireReconciliation(PaymentAttempt attempt, String error) {
        requireUpdated(
                paymentRepository.requireReconciliation(
                        attempt.paymentId(),
                        error,
                        attempt.claimToken()
                ),
                attempt.paymentId()
        );
        meterRegistry.counter(
                "payments.processing.reconciliation_required",
                "reason", REASON_RECONCILIATION_REQUIRED
        ).increment();
    }

    @Transactional
    public void deferReconciliation(PaymentAttempt attempt, String error) {
        Instant nextAttemptAt = Instant.now().plus(
                reconciliationRetryPolicy.backoff(attempt.reconciliationAttemptCount())
        );
        PaymentStatus status = paymentRepository.deferReconciliationOrManual(
                attempt.paymentId(),
                nextAttemptAt,
                error,
                reconciliationMaxAttempts,
                attempt.claimToken()
        ).orElseThrow(() -> new IllegalStateException(
                "Payment is no longer claimed for reconciliation: " + attempt.paymentId()
        ));
        if (status == PaymentStatus.MANUAL_RECONCILIATION_REQUIRED) {
            enqueueTimedOut(attempt, error);
            meterRegistry.counter(
                    "payments.manual.reconciliation.required",
                    "reason", REASON_RECONCILIATION_EXHAUSTED
            ).increment();
            meterRegistry.counter("payments.auto.reconciliation.exhausted").increment();
        } else {
            meterRegistry.counter("payments.reconciliation.retry_scheduled").increment();
        }
    }

    @Transactional
    public void failReconciliation(PaymentAttempt attempt, String error) {
        requireUpdated(
                paymentRepository.markFailed(
                        attempt.paymentId(),
                        error,
                        attempt.claimToken()
                ),
                attempt.paymentId()
        );
        enqueueTerminalResult(attempt, PaymentStatus.FAILED, null, error);
        meterRegistry.counter(
                "payments.processing.completed",
                "status", PaymentStatus.FAILED.name()
        ).increment();
        meterRegistry.counter(
                "payments.processing.failed",
                "reason", "reconciliation_confirmed_no_charge"
        ).increment();
    }

    @Transactional
    public void fail(PaymentAttempt attempt, String error) {
        requireUpdated(
                paymentRepository.markFailed(
                        attempt.paymentId(),
                        error,
                        attempt.claimToken()
                ),
                attempt.paymentId()
        );
        enqueueTerminalResult(attempt, PaymentStatus.FAILED, null, error);
        meterRegistry.counter(
                "payments.processing.completed",
                "status", PaymentStatus.FAILED.name()
        ).increment();
        meterRegistry.counter(
                "payments.processing.failed",
                "reason", REASON_PERMANENT_ERROR
        ).increment();
    }

    private void enqueueTimedOut(PaymentAttempt attempt, String reason) {
        if (outboxRepository.existsByPaymentId(attempt.paymentId())) {
            return;
        }
        String failureReason = reason == null || reason.isBlank()
                ? "Payment outcome unresolved after automatic retries and reconciliation"
                : reason;
        outboxRepository.enqueue(resultFactory.createTimedOut(attempt, failureReason));
    }

    private void enqueueTerminalResult(
            PaymentAttempt attempt,
            PaymentStatus status,
            String gatewayReference,
            String failureReason
    ) {
        if (outboxRepository.existsByPaymentId(attempt.paymentId())) {
            return;
        }
        outboxRepository.enqueue(resultFactory.create(
                attempt,
                status,
                gatewayReference,
                failureReason
        ));
    }

    private String failureReason(PaymentStatus status, PaymentGatewayResult result) {
        if (!status.isFailure()) {
            return null;
        }
        if (result.declineCode() != null && !result.declineCode().isBlank()) {
            return "Payment declined: " + result.declineCode();
        }
        return "Payment declined by gateway";
    }

    private PaymentStatus toPaymentStatus(PaymentGatewayResult.Status status) {
        return switch (status) {
            case APPROVED -> PaymentStatus.SUCCEEDED;
            case DECLINED -> PaymentStatus.DECLINED;
        };
    }

    private void requireUpdated(int updated, UUID paymentId) {
        if (updated != 1) {
            throw new IllegalStateException("Payment is no longer claimed for processing: " + paymentId);
        }
    }
}
