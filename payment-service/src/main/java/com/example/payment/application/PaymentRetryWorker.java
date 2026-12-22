package com.example.payment.application;

import com.example.payment.domain.PaymentAttempt;
import com.example.payment.gateway.PaymentGatewayResult;
import com.example.payment.gateway.PaymentLookupResult;
import com.example.payment.gateway.PermanentPaymentGatewayException;
import com.example.payment.gateway.TransientPaymentGatewayException;
import com.example.payment.gateway.UnknownPaymentOutcomeException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PaymentRetryWorker {

    private static final Logger logger = LoggerFactory.getLogger(PaymentRetryWorker.class);

    private final PaymentProcessingService paymentProcessingService;
    private final PaymentRecoveryService recoveryService;
    private final MeterRegistry meterRegistry;

    public PaymentRetryWorker(
            PaymentProcessingService paymentProcessingService,
            PaymentRecoveryService recoveryService,
            MeterRegistry meterRegistry
    ) {
        this.paymentProcessingService = paymentProcessingService;
        this.recoveryService = recoveryService;
        this.meterRegistry = meterRegistry;
    }

    @Scheduled(
            fixedDelayString = "${app.retry.poll-interval:1s}",
            initialDelayString = "${app.retry.poll-interval:1s}"
    )
    public void processDuePayments() {
        for (PaymentAttempt attempt : paymentProcessingService.claimDuePayments()) {
            Timer.Sample attemptSample = Timer.start(meterRegistry);
            String attemptOutcome = null;
            try {
                if (attempt.attemptCount() > 1) {
                    attemptOutcome = lookupBeforeCharge(attempt);
                    if (attemptOutcome != null) {
                        continue;
                    }
                }

                String ineligibleReason = preChargeValidation(attempt);
                if (ineligibleReason != null) {
                    paymentProcessingService.fail(attempt, ineligibleReason);
                    attemptOutcome = "failed";
                    meterRegistry.counter("payments.mit.unusable_payment_method").increment();
                    continue;
                }

                attemptOutcome = charge(attempt);
            } catch (Exception exception) {
                attemptOutcome = "failed";
                logger.error("Unexpected error processing payment {}", attempt.paymentId(), exception);
            } finally {
                attemptSample.stop(Timer.builder("payments.processing.attempt.duration")
                        .tag("outcome", attemptOutcome == null ? "failed" : attemptOutcome)
                        .register(meterRegistry));
            }
        }
    }

    private String preChargeValidation(PaymentAttempt attempt) {
        if (attempt.paymentMethodId() == null || attempt.paymentMethodToken() == null) {
            return attempt.lastError() == null
                    ? "No saved payment method"
                    : attempt.lastError();
        }
        return paymentProcessingService.validateBeforeCharge(attempt);
    }

    /**
     * Performs lookup-before-charge for retries. Returns a non-null outcome when
     * the payment was terminally resolved or moved to reconciliation; returns
     * {@code null} when the charge should be attempted.
     */
    private String lookupBeforeCharge(PaymentAttempt attempt) {
        PaymentLookupResult lookup;
        try {
            lookup = recoveryService.lookup(attempt, "auto_retry");
        } catch (TransientPaymentGatewayException exception) {
            boolean reconciliationRequired = paymentProcessingService.retry(
                    attempt,
                    exception.getMessage()
            );
            logger.warn(
                    "Payment {} lookup attempt {} failed; next retry scheduled",
                    attempt.paymentId(),
                    attempt.attemptCount(),
                    exception
            );
            return reconciliationRequired ? "reconciliation_required" : "retried";
        } catch (PermanentPaymentGatewayException | UnknownPaymentOutcomeException exception) {
            paymentProcessingService.requireReconciliation(attempt, exception.getMessage());
            logger.error(
                    "Payment {} lookup before retry did not produce a usable outcome",
                    attempt.paymentId(),
                    exception
            );
            return "reconciliation_required";
        }

        if (lookup == null || lookup.status() == null) {
            paymentProcessingService.requireReconciliation(
                    attempt,
                    "Payment gateway returned no lookup status"
            );
            return "reconciliation_required";
        }

        return switch (lookup.status()) {
            case FOUND -> {
                if (lookup.result() == null) {
                    paymentProcessingService.requireReconciliation(
                            attempt,
                            "Payment gateway found a charge without an outcome"
                    );
                    yield "reconciliation_required";
                }
                paymentProcessingService.complete(attempt, lookup.result());
                yield lookup.result().status() == PaymentGatewayResult.Status.APPROVED
                        ? "succeeded"
                        : "declined";
            }
            case NOT_FOUND -> null;
            case UNKNOWN -> {
                paymentProcessingService.requireReconciliation(
                        attempt,
                        "Payment gateway could not determine the charge outcome"
                );
                yield "reconciliation_required";
            }
        };
    }

    private String charge(PaymentAttempt attempt) {
        Timer.Sample gatewaySample = Timer.start(meterRegistry);
        String gatewayResult = null;
        try {
            PaymentGatewayResult result = recoveryService.charge(attempt);
            gatewayResult = result.status() == PaymentGatewayResult.Status.APPROVED
                    ? "approved"
                    : "declined";
            paymentProcessingService.complete(attempt, result);
            return result.status() == PaymentGatewayResult.Status.APPROVED
                    ? "succeeded"
                    : "declined";
        } catch (TransientPaymentGatewayException exception) {
            gatewayResult = "transient_error";
            boolean reconciliationRequired = paymentProcessingService.retry(
                    attempt,
                    exception.getMessage()
            );
            logger.warn(
                    "Payment {} gateway attempt {} failed; next retry scheduled",
                    attempt.paymentId(),
                    attempt.attemptCount(),
                    exception
            );
            return reconciliationRequired ? "reconciliation_required" : "retried";
        } catch (PermanentPaymentGatewayException exception) {
            gatewayResult = "permanent_error";
            paymentProcessingService.fail(attempt, exception.getMessage());
            logger.error("Payment {} permanently rejected by gateway", attempt.paymentId(), exception);
            return "failed";
        } catch (UnknownPaymentOutcomeException exception) {
            gatewayResult = "unknown_outcome";
            paymentProcessingService.requireReconciliation(attempt, exception.getMessage());
            logger.error(
                    "Payment {} has an unknown gateway outcome; reconciliation required",
                    attempt.paymentId(),
                    exception
            );
            return "reconciliation_required";
        } finally {
            if (gatewayResult != null) {
                recordGateway(gatewayResult, gatewaySample);
            }
        }
    }

    private void recordGateway(String result, Timer.Sample sample) {
        sample.stop(Timer.builder("payments.gateway.request.duration")
                .tag("result", result)
                .register(meterRegistry));
        meterRegistry.counter("payments.gateway.requests", "result", result).increment();
    }
}
