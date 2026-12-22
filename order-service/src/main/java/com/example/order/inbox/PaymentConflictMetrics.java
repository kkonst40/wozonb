package com.example.order.inbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class PaymentConflictMetrics {

    public PaymentConflictMetrics(MeterRegistry meterRegistry, PaymentConflictRepository repository) {
        Gauge.builder(
                        "orders.payment.conflicts.open",
                        repository,
                        conflictRepository -> (double) conflictRepository.countByResolvedAtIsNull()
                )
                .description("Number of unresolved payment conflicts")
                .register(meterRegistry);
    }
}
