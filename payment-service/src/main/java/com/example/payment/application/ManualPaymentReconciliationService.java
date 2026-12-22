package com.example.payment.application;

import com.example.payment.domain.PaymentAttempt;
import com.example.payment.domain.PaymentStatus;
import com.example.payment.gateway.PaymentGatewayResult;
import com.example.payment.gateway.PaymentLookupResult;
import com.example.payment.gateway.PermanentPaymentGatewayException;
import com.example.payment.gateway.TransientPaymentGatewayException;
import com.example.payment.gateway.UnknownPaymentOutcomeException;
import com.example.payment.repository.ManualReconciliationEntry;
import com.example.payment.repository.PaymentRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class ManualPaymentReconciliationService {

    private static final Logger logger = LoggerFactory.getLogger(ManualPaymentReconciliationService.class);

    private final PaymentRepository paymentRepository;
    private final PaymentProcessingService paymentProcessingService;
    private final PaymentRecoveryService recoveryService;
    private final MeterRegistry meterRegistry;

    public ManualPaymentReconciliationService(
            PaymentRepository paymentRepository,
            PaymentProcessingService paymentProcessingService,
            PaymentRecoveryService recoveryService,
            MeterRegistry meterRegistry
    ) {
        this.paymentRepository = paymentRepository;
        this.paymentProcessingService = paymentProcessingService;
        this.recoveryService = recoveryService;
        this.meterRegistry = meterRegistry;
    }

    public List<ManualReconciliationQueueItem> queue(int limit) {
        return paymentRepository.findManualReconciliationQueue(limit).stream()
                .map(this::toQueueItem)
                .toList();
    }

    public ManualReconciliationResult reconcile(
            UUID paymentId,
            ManualReconciliationMode requestedMode,
            String operator,
            String note
    ) {
        ManualReconciliationMode mode = requestedMode == null
                ? ManualReconciliationMode.RECONCILE
                : requestedMode;
        PaymentStatus currentStatus = paymentRepository.findStatusById(paymentId)
                .orElseThrow(() -> new PaymentNotFoundException(paymentId));
        if (currentStatus != PaymentStatus.MANUAL_RECONCILIATION_REQUIRED) {
            throw new ManualReconciliationConflictException(
                    "Payment is not awaiting manual reconciliation: " + paymentId
                            + " (status=" + currentStatus + ")"
            );
        }

        if (mode == ManualReconciliationMode.LOOKUP_AND_RETRY
                && paymentRepository.hasTimedOutResult(paymentId)) {
            throw new ManualReconciliationConflictException(
                    "Payment timed out and the order is cancelled; new charges are not allowed"
            );
        }

        if (mode == ManualReconciliationMode.LOOKUP_ONLY) {
            PaymentAttempt attempt = paymentRepository.findAttemptById(paymentId)
                    .orElseThrow(() -> new PaymentNotFoundException(paymentId));
            return lookupOnly(attempt);
        }

        PaymentAttempt attempt = paymentProcessingService.claimManualReconciliation(
                paymentId,
                operator,
                note
        ).orElseThrow(() -> new ManualReconciliationConflictException(
                "Payment is already being reconciled: " + paymentId
        ));
        return perform(attempt, mode);
    }

    private ManualReconciliationResult lookupOnly(PaymentAttempt attempt) {
        String outcome;
        try {
            PaymentLookupResult lookup = recoveryService.lookup(attempt, "manual");
            outcome = lookupOutcome(lookup);
        } catch (TransientPaymentGatewayException
                 | UnknownPaymentOutcomeException
                 | PermanentPaymentGatewayException exception) {
            logger.warn(
                    "Manual lookup failed for payment {}: {}",
                    attempt.paymentId(),
                    exception.getMessage(),
                    exception
            );
            outcome = "LOOKUP_ERROR";
        }
        return result(attempt.paymentId(), outcome, null);
    }

    private ManualReconciliationResult perform(
            PaymentAttempt attempt,
            ManualReconciliationMode mode
    ) {
        Timer.Sample sample = Timer.start(meterRegistry);
        String outcome = "STILL_MANUAL";
        try {
            PaymentLookupResult lookup = recoveryService.lookup(attempt, "manual");
            if (lookup == null || lookup.status() == null) {
                markManual(attempt, "Payment gateway returned no lookup status");
                return result(attempt.paymentId(), outcome, "Payment gateway returned no lookup status");
            }

            switch (lookup.status()) {
                case FOUND -> {
                    if (lookup.result() == null) {
                        markManual(attempt, "Payment gateway found a charge without an outcome");
                        return result(
                                attempt.paymentId(),
                                outcome,
                                "Payment gateway found a charge without an outcome"
                        );
                    }
                    paymentProcessingService.complete(attempt, lookup.result());
                    outcome = "COMPLETED_" + lookup.result().status().name();
                    return result(attempt.paymentId(), outcome, "Charge found in payment gateway");
                }
                case NOT_FOUND -> {
                    if (mode == ManualReconciliationMode.RECONCILE) {
                        paymentProcessingService.failReconciliation(
                                attempt,
                                "Payment gateway confirmed no charge for the idempotency key"
                        );
                        outcome = "COMPLETED_FAILED";
                        return result(
                                attempt.paymentId(),
                                outcome,
                                "Payment gateway confirmed no charge"
                        );
                    }

                    String ineligibleReason = paymentProcessingService.validateBeforeCharge(attempt);
                    if (ineligibleReason != null) {
                        markManual(attempt, ineligibleReason);
                        return result(attempt.paymentId(), outcome, ineligibleReason);
                    }

                    PaymentGatewayResult charge = recoveryService.charge(attempt);
                    paymentProcessingService.complete(attempt, charge);
                    outcome = "CHARGE_" + charge.status().name();
                    return result(attempt.paymentId(), outcome, "Manual charge completed");
                }
                case UNKNOWN -> {
                    markManual(attempt, "Payment gateway could not determine the charge outcome");
                    return result(
                            attempt.paymentId(),
                            outcome,
                            "Payment gateway could not determine the charge outcome"
                    );
                }
            }
            return result(attempt.paymentId(), outcome, null);
        } catch (TransientPaymentGatewayException
                 | UnknownPaymentOutcomeException
                 | PermanentPaymentGatewayException exception) {
            logger.warn(
                    "Manual reconciliation for payment {} did not produce a definitive outcome: {}",
                    attempt.paymentId(),
                    exception.getMessage(),
                    exception
            );
            markManual(attempt, exception.getMessage());
            return result(attempt.paymentId(), outcome, exception.getMessage());
        } catch (Exception exception) {
            logger.error(
                    "Unexpected manual reconciliation error for payment {}",
                    attempt.paymentId(),
                    exception
            );
            markManual(attempt, exception.getMessage());
            return result(attempt.paymentId(), outcome, exception.getMessage());
        } finally {
            String metricOutcome = outcome.toLowerCase(Locale.ROOT);
            meterRegistry.counter(
                    "payments.manual.reconciliation.resolved",
                    "result", metricOutcome
            ).increment();
            sample.stop(Timer.builder("payments.manual.reconciliation.duration")
                    .tag("result", metricOutcome)
                    .register(meterRegistry));
        }
    }

    private String lookupOutcome(PaymentLookupResult lookup) {
        if (lookup == null || lookup.status() == null) {
            return "LOOKUP_UNKNOWN";
        }
        return switch (lookup.status()) {
            case FOUND -> "LOOKUP_FOUND";
            case NOT_FOUND -> "LOOKUP_NOT_FOUND";
            case UNKNOWN -> "LOOKUP_UNKNOWN";
        };
    }

    private void markManual(PaymentAttempt attempt, String error) {
        String reason = error == null || error.isBlank()
                ? "Manual reconciliation remains unresolved"
                : error;
        try {
            paymentProcessingService.markManualReconciliationRequired(attempt, reason);
        } catch (RuntimeException exception) {
            logger.warn(
                    "Could not return payment {} to manual reconciliation: {}",
                    attempt.paymentId(),
                    exception.getMessage()
            );
        }
    }

    private ManualReconciliationResult result(UUID paymentId, String outcome, String message) {
        ManualReconciliationEntry entry = paymentRepository.findManualEntry(paymentId)
                .orElseThrow(() -> new PaymentNotFoundException(paymentId));
        return new ManualReconciliationResult(
                entry.paymentId(),
                entry.orderId(),
                entry.status().name(),
                outcome,
                entry.manualRetryCount(),
                entry.manualReconciliationSince(),
                entry.amount(),
                entry.currency(),
                message == null ? entry.lastError() : message,
                entry.createdAt()
        );
    }

    private ManualReconciliationQueueItem toQueueItem(ManualReconciliationEntry entry) {
        return new ManualReconciliationQueueItem(
                entry.paymentId(),
                entry.orderId(),
                entry.status().name(),
                entry.attemptCount(),
                entry.reconciliationAttemptCount(),
                entry.manualRetryCount(),
                entry.manualReconciliationSince(),
                entry.amount(),
                entry.currency(),
                entry.lastError(),
                entry.createdAt()
        );
    }
}
