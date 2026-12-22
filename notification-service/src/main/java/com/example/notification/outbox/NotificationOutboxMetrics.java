package com.example.notification.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class NotificationOutboxMetrics {

    public NotificationOutboxMetrics(
            MeterRegistry meterRegistry,
            NotificationOutboxRepository outboxRepository
    ) {
        Gauge.builder(
                        "notifications.outbox.pending",
                        outboxRepository,
                        repository -> (double) repository.countPending()
                )
                .description("Number of unpublished notification outbox events")
                .register(meterRegistry);
    }
}
