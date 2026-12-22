package com.example.payment.outbox;

import com.example.payment.domain.RetryPolicy;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.apache.kafka.common.KafkaException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
public class PaymentResultOutboxPublisher {

    private static final Logger logger = LoggerFactory.getLogger(PaymentResultOutboxPublisher.class);

    private final PaymentResultOutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final MeterRegistry meterRegistry;
    private final String topic;
    private final Duration claimLease;
    private final RetryPolicy retryPolicy;
    private final int batchSize;
    private final Duration sendTimeout;

    public PaymentResultOutboxPublisher(
            PaymentResultOutboxRepository outboxRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            @Qualifier("outboxRetryPolicy") RetryPolicy retryPolicy,
            MeterRegistry meterRegistry,
            @Value("${app.kafka.topics.payment-results:payment-results}") String topic,
            @Value("${app.outbox.claim-lease:1m}") Duration claimLease,
            @Value("${app.outbox.batch-size:50}") int batchSize,
            @Value("${app.outbox.send-timeout:10s}") Duration sendTimeout
    ) {
        if (claimLease.isNegative() || claimLease.isZero()
                || batchSize < 1
                || sendTimeout.isNegative() || sendTimeout.isZero()) {
            throw new IllegalArgumentException("Invalid payment result outbox configuration");
        }
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.retryPolicy = retryPolicy;
        this.meterRegistry = meterRegistry;
        this.topic = topic;
        this.claimLease = claimLease;
        this.batchSize = batchSize;
        this.sendTimeout = sendTimeout;
    }

    @Scheduled(
            fixedDelayString = "${app.outbox.poll-interval:1s}",
            initialDelayString = "${app.outbox.poll-interval:1s}"
    )
    public void publishPendingEvents() {
        for (OutboxMessage message : outboxRepository.claimBatch(claimLease, batchSize)) {
            Timer.Sample sample = Timer.start(meterRegistry);
            try {
                kafkaTemplate.send(topic, message.orderId().toString(), message.payload())
                        .get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
                sample.stop(publishTimer(message.eventType()));
                outboxRepository.markPublished(message);
                meterRegistry.counter(
                        "payments.outbox.published",
                        "event_type", message.eventType()
                ).increment();
            } catch (InterruptedException exception) {
                sample.stop(publishTimer(message.eventType()));
                Thread.currentThread().interrupt();
                releaseForRetry(message, exception);
                return;
            } catch (ExecutionException | TimeoutException | KafkaException exception) {
                sample.stop(publishTimer(message.eventType()));
                releaseForRetry(message, exception);
            }
        }
    }

    private void releaseForRetry(OutboxMessage message, Exception exception) {
        String error = exception.getMessage() == null
                ? exception.getClass().getSimpleName()
                : exception.getMessage();
        int updated = outboxRepository.releaseForRetry(
                message,
                retryPolicy.backoff(message.attempts()),
                error
        );
        meterRegistry.counter(
                "payments.outbox.publish.failures",
                "event_type", message.eventType(),
                "error_type", errorType(exception)
        ).increment();
        if (updated != 1) {
            logger.warn("Could not release payment result event {} for retry", message.eventId());
        }
        logger.error("Failed to publish payment result event {} to topic {}", message.eventId(), topic, exception);
    }

    private Timer publishTimer(String eventType) {
        return Timer.builder("payments.outbox.publish.duration")
                .tag("event_type", eventType)
                .register(meterRegistry);
    }

    private String errorType(Exception exception) {
        if (exception instanceof ExecutionException && exception.getCause() != null) {
            return exception.getCause().getClass().getSimpleName();
        }
        return exception.getClass().getSimpleName();
    }
}
