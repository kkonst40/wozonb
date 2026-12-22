package com.example.order.outbox;

import com.example.order.domain.OrderStatus;
import com.example.order.messaging.contract.OrderCreatedEvent;
import com.example.order.repository.OrderRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
public class OutboxPublisher {

    private static final Logger logger = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxEventRepository outboxEventRepository;
    private final OutboxDeadLetterService deadLetterService;
    private final OrderRepository orderRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final TransactionTemplate transactionTemplate;
    private final MeterRegistry meterRegistry;
    private final String topic;
    private final int batchSize;
    private final Duration sendTimeout;
    private final Duration retryBaseDelay;
    private final Duration retryMaxDelay;
    private final Duration deadLetterAfter;
    private final int deadLetterAfterAttempts;
    private final Duration claimLease;

    public OutboxPublisher(
            OutboxEventRepository outboxEventRepository,
            OutboxDeadLetterService deadLetterService,
            OrderRepository orderRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            TransactionTemplate transactionTemplate,
            MeterRegistry meterRegistry,
            @Value("${app.kafka.topics.order-events:order-events}") String topic,
            @Value("${app.outbox.batch-size:100}") int batchSize,
            @Value("${app.outbox.send-timeout:10s}") Duration sendTimeout,
            @Value("${app.outbox.retry-base-delay:5s}") Duration retryBaseDelay,
            @Value("${app.outbox.retry-max-delay:5m}") Duration retryMaxDelay,
            @Value("${app.outbox.dead-letter-after:1h}") Duration deadLetterAfter,
            @Value("${app.outbox.dead-letter-after-attempts:50}") int deadLetterAfterAttempts,
            @Value("${app.outbox.claim-lease:1m}") Duration claimLease
    ) {
        if (batchSize < 1
                || sendTimeout.isNegative() || sendTimeout.isZero()
                || retryBaseDelay.isNegative() || retryBaseDelay.isZero()
                || retryMaxDelay.compareTo(retryBaseDelay) < 0
                || deadLetterAfter.isNegative() || deadLetterAfter.isZero()
                || deadLetterAfterAttempts < 1
                || claimLease.isNegative() || claimLease.isZero()) {
            throw new IllegalArgumentException("Invalid order outbox configuration");
        }
        this.outboxEventRepository = outboxEventRepository;
        this.deadLetterService = deadLetterService;
        this.orderRepository = orderRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.transactionTemplate = transactionTemplate;
        this.meterRegistry = meterRegistry;
        this.topic = topic;
        this.batchSize = batchSize;
        this.sendTimeout = sendTimeout;
        this.retryBaseDelay = retryBaseDelay;
        this.retryMaxDelay = retryMaxDelay;
        this.deadLetterAfter = deadLetterAfter;
        this.deadLetterAfterAttempts = deadLetterAfterAttempts;
        this.claimLease = claimLease;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval:5s}")
    public void publishPendingEvents() {
        for (PendingOutboxEvent event : claimBatch()) {
            if (shouldSkip(event)) {
                continue;
            }
            Timer.Sample sample = Timer.start(meterRegistry);
            try {
                kafkaTemplate.send(topic, event.aggregateId().toString(), event.payload())
                        .get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
                sample.stop(publishTimer(event.eventType()));
                if (markPublished(event)) {
                    meterRegistry.counter(
                            "orders.outbox.published",
                            "event_type", event.eventType()
                    ).increment();
                }
            } catch (InterruptedException exception) {
                sample.stop(publishTimer(event.eventType()));
                Thread.currentThread().interrupt();
                recordFailure(event, exception);
                break;
            } catch (ExecutionException | TimeoutException | KafkaException exception) {
                sample.stop(publishTimer(event.eventType()));
                boolean continueBatch = continueAfterFailure(exception);
                recordFailure(event, exception);
                if (!continueBatch) {
                    break;
                }
            } catch (RuntimeException exception) {
                sample.stop(publishTimer(event.eventType()));
                recordFailure(event, exception);
            }
        }
    }

    private List<PendingOutboxEvent> claimBatch() {
        List<PendingOutboxEvent> batch = transactionTemplate.execute(status -> {
            List<OutboxEventEntity> events =
                    outboxEventRepository.findPendingBatch(batchSize, claimLease.toMillis());
            Instant now = Instant.now();
            List<PendingOutboxEvent> claimed = new ArrayList<>(events.size());
            for (OutboxEventEntity event : events) {
                UUID claimToken = UUID.randomUUID();
                event.claim(claimToken, now);
                claimed.add(new PendingOutboxEvent(
                        event.getId(),
                        event.getAggregateId(),
                        event.getEventType(),
                        event.getPayload(),
                        event.getAttempts(),
                        event.getCreatedAt(),
                        claimToken
                ));
            }
            return claimed;
        });
        return batch == null ? List.of() : batch;
    }

    private boolean shouldSkip(PendingOutboxEvent event) {
        if (!OrderCreatedEvent.EVENT_TYPE.equals(event.eventType())) {
            return false;
        }
        OrderStatus status = orderRepository.findStatusById(event.aggregateId()).orElse(null);
        if (status == OrderStatus.PENDING) {
            return false;
        }
        transactionTemplate.executeWithoutResult(transactionStatus ->
                outboxEventRepository.deleteUnpublished(event.id(), event.claimToken())
        );
        meterRegistry.counter("orders.outbox.skipped_not_pending").increment();
        logger.warn("Skipping outbox event {} for order {} in status {}",
                event.id(), event.aggregateId(), status);
        return true;
    }

    private boolean markPublished(PendingOutboxEvent event) {
        Integer updated = transactionTemplate.execute(status ->
                outboxEventRepository.markPublished(
                        event.id(),
                        event.claimToken(),
                        Instant.now()
                )
        );
        if (updated == null || updated != 1) {
            logger.warn("Outbox event {} was already published or claim expired", event.id());
            return false;
        }
        return true;
    }

    private void recordFailure(PendingOutboxEvent event, Exception exception) {
        String error = exception.getMessage() == null
                ? exception.getClass().getSimpleName()
                : exception.getMessage();
        int attempts = event.attempts() + 1;
        Instant now = Instant.now();

        if (attempts >= deadLetterAfterAttempts
                || event.createdAt().plus(deadLetterAfter).isBefore(now)) {
            try {
                if (deadLetterService.move(event.id(), event.claimToken(), error)) {
                    meterRegistry.counter(
                            "orders.outbox.dead_lettered",
                            "event_type", event.eventType()
                    ).increment();
                    logger.error("Moved outbox event {} to dead letter", event.id(), exception);
                    return;
                }
            } catch (RuntimeException deadLetterException) {
                logger.error("Could not move outbox event {} to dead letter", event.id(), deadLetterException);
            }
        }

        Instant nextAttemptAt = now.plus(backoff(attempts));
        transactionTemplate.executeWithoutResult(status ->
                outboxEventRepository.recordFailure(
                        event.id(),
                        event.claimToken(),
                        error,
                        nextAttemptAt
                )
        );
        meterRegistry.counter(
                "orders.outbox.publish.failures",
                "event_type", event.eventType(),
                "error_type", errorType(exception)
        ).increment();
        meterRegistry.counter("orders.outbox.retries").increment();
        logger.error("Failed to publish outbox event {} to topic {}", event.id(), topic, exception);
    }

    private Duration backoff(int attempts) {
        long delay = retryBaseDelay.toMillis();
        long maxDelay = retryMaxDelay.toMillis();
        for (int attempt = 1; attempt < attempts && delay < maxDelay; attempt++) {
            delay = delay > maxDelay / 2 ? maxDelay : delay * 2;
        }
        return Duration.ofMillis(Math.min(delay, maxDelay));
    }

    private boolean continueAfterFailure(Exception exception) {
        Throwable cause = exception instanceof ExecutionException && exception.getCause() != null
                ? exception.getCause()
                : exception;
        if (cause instanceof RecordTooLargeException) {
            return true;
        }
        return !(cause instanceof KafkaException) && !(cause instanceof TimeoutException);
    }

    private Timer publishTimer(String eventType) {
        return Timer.builder("orders.outbox.publish.duration")
                .tag("event_type", eventType)
                .register(meterRegistry);
    }

    private String errorType(Exception exception) {
        if (exception instanceof ExecutionException && exception.getCause() != null) {
            return exception.getCause().getClass().getSimpleName();
        }
        return exception.getClass().getSimpleName();
    }

    private record PendingOutboxEvent(
            UUID id,
            UUID aggregateId,
            String eventType,
            String payload,
            int attempts,
            Instant createdAt,
            UUID claimToken
    ) {
    }
}
