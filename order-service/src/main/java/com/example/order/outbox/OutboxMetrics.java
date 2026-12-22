package com.example.order.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
public class OutboxMetrics {

    public OutboxMetrics(
            MeterRegistry meterRegistry,
            OutboxEventRepository outboxEventRepository,
            OutboxDeadLetterRepository deadLetterRepository
    ) {
        Gauge.builder(
                        "orders.outbox.pending",
                        outboxEventRepository,
                        repository -> (double) repository.countPending()
                )
                .description("Number of unpublished order outbox events")
                .register(meterRegistry);

        Gauge.builder(
                        "orders.outbox.oldest.pending.age.seconds",
                        outboxEventRepository,
                        repository -> repository.oldestPendingCreatedAt()
                                .map(createdAt -> (double) Duration.between(createdAt, Instant.now()).getSeconds())
                                .orElse(0.0)
                )
                .description("Age of the oldest unpublished order outbox event in seconds")
                .register(meterRegistry);

        Gauge.builder(
                        "orders.outbox.dead.letter",
                        deadLetterRepository,
                        repository -> (double) repository.count()
                )
                .description("Number of order outbox events in dead letter")
                .register(meterRegistry);
    }
}
