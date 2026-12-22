package com.example.payment.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class PaymentResultOutboxMetrics {

    public PaymentResultOutboxMetrics(
            MeterRegistry meterRegistry,
            PaymentResultOutboxRepository outboxRepository
    ) {
        Gauge.builder(
                        "payments.outbox.pending",
                        outboxRepository,
                        repository -> (double) repository.countPending()
                )
                .description("Number of unpublished payment result outbox events")
                .register(meterRegistry);
    }
}
