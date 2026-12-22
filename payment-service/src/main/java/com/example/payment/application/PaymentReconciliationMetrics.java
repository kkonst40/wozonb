package com.example.payment.application;

import com.example.payment.repository.PaymentRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
public class PaymentReconciliationMetrics {

    public PaymentReconciliationMetrics(
            MeterRegistry meterRegistry,
            PaymentRepository repository,
            @Value("${app.retry.processing-lease:2m}") Duration processingLease
    ) {
        Gauge.builder(
                        "payments.reconciliation.pending",
                        repository,
                        PaymentRepository::countReconciliationPending
                )
                .description("Payments awaiting a definitive gateway outcome")
                .register(meterRegistry);

        Gauge.builder(
                        "payments.manual.reconciliation.pending",
                        repository,
                        PaymentRepository::countManualReconciliationPending
                )
                .description("Payments awaiting manual reconciliation")
                .register(meterRegistry);

        Gauge.builder(
                        "payments.manual.reconciliation.oldest.age.seconds",
                        repository,
                        source -> source.oldestManualReconciliationSince()
                                .map(since -> (double) Duration.between(since, Instant.now()).getSeconds())
                                .orElse(0.0)
                )
                .description("Age of the oldest payment awaiting manual reconciliation")
                .register(meterRegistry);

        Gauge.builder(
                        "payments.reconciling.stuck",
                        repository,
                        source -> (double) source.countStuckReconciling(processingLease)
                )
                .description("Payments stuck in RECONCILING beyond the processing lease")
                .register(meterRegistry);
    }
}
