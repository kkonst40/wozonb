package com.example.payment.application;

import com.example.payment.domain.PaymentAttempt;
import com.example.payment.gateway.PaymentLookupResult;
import com.example.payment.gateway.PermanentPaymentGatewayException;
import com.example.payment.gateway.TransientPaymentGatewayException;
import com.example.payment.gateway.UnknownPaymentOutcomeException;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PaymentReconciliationWorker {

    private static final Logger logger = LoggerFactory.getLogger(PaymentReconciliationWorker.class);

    private final PaymentProcessingService paymentProcessingService;
    private final PaymentRecoveryService recoveryService;
    private final MeterRegistry meterRegistry;

    public PaymentReconciliationWorker(
            PaymentProcessingService paymentProcessingService,
            PaymentRecoveryService recoveryService,
            MeterRegistry meterRegistry
    ) {
        this.paymentProcessingService = paymentProcessingService;
        this.recoveryService = recoveryService;
        this.meterRegistry = meterRegistry;
    }

    @Scheduled(
            fixedDelayString = "${app.retry.reconciliation-poll-interval:1s}",
            initialDelayString = "${app.retry.reconciliation-poll-interval:1s}"
    )
    public void reconcilePayments() {
        for (PaymentAttempt attempt : paymentProcessingService.claimDueReconciliation()) {
            try {
                PaymentLookupResult result = recoveryService.lookup(
                        attempt,
                        "auto_reconciliation"
                );
                if (result == null || result.status() == null) {
                    defer(attempt, "Payment gateway returned no reconciliation status");
                    continue;
                }

                switch (result.status()) {
                    case FOUND -> {
                        if (result.result() == null) {
                            defer(attempt, "Payment gateway found a charge without an outcome");
                            continue;
                        }
                        paymentProcessingService.complete(attempt, result.result());
                        meterRegistry.counter("payments.reconciliation.resolved", "status",
                                result.result().status().name()).increment();
                    }
                    case NOT_FOUND -> {
                        paymentProcessingService.failReconciliation(
                                attempt,
                                "Payment gateway confirmed no charge for the idempotency key"
                        );
                        meterRegistry.counter("payments.reconciliation.resolved", "status", "NOT_FOUND")
                                .increment();
                    }
                    case UNKNOWN -> defer(attempt, "Payment gateway could not determine the charge outcome");
                }
            } catch (TransientPaymentGatewayException
                     | UnknownPaymentOutcomeException
                     | PermanentPaymentGatewayException exception) {
                defer(attempt, exception.getMessage());
            } catch (Exception exception) {
                logger.error("Unexpected error reconciling payment {}", attempt.paymentId(), exception);
                // Leave RECONCILING leased; the repository will make it eligible again after the lease.
            }
        }
    }

    private void defer(PaymentAttempt attempt, String reason) {
        String error = reason == null || reason.isBlank()
                ? "Payment gateway outcome remains unknown"
                : reason;
        paymentProcessingService.deferReconciliation(attempt, error);
        meterRegistry.counter("payments.reconciliation.deferred").increment();
        logger.warn("Payment {} remains unresolved after gateway reconciliation: {}",
                attempt.paymentId(), error);
    }
}
