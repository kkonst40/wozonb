package com.example.payment.outbox;

import com.example.payment.domain.RetryPolicy;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentResultOutboxPublisherTest {

    @Test
    void recordsFailureMetricsWhenKafkaSendFails() {
        PaymentResultOutboxRepository repository = mock(PaymentResultOutboxRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        OutboxMessage message = newMessage();

        when(repository.claimBatch(Duration.ofMinutes(1), 50)).thenReturn(List.of(message));
        when(kafkaTemplate.send("payment-results", message.orderId().toString(), message.payload()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka down")));
        when(repository.releaseForRetry(eq(message), any(Duration.class), contains("kafka down")))
                .thenReturn(1);

        PaymentResultOutboxPublisher publisher = newPublisher(repository, kafkaTemplate, meterRegistry);
        publisher.publishPendingEvents();

        verify(repository).releaseForRetry(eq(message), any(Duration.class), contains("kafka down"));
        verify(repository, never()).markPublished(any());

        Counter failures = meterRegistry.find("payments.outbox.publish.failures")
                .tag("event_type", "PaymentSucceeded")
                .tag("error_type", "RuntimeException")
                .counter();
        assertNotNull(failures);
        assertEquals(1.0, failures.count());
        assertNull(meterRegistry.find("payments.outbox.published").counter());

        Timer duration = meterRegistry.find("payments.outbox.publish.duration")
                .tag("event_type", "PaymentSucceeded")
                .timer();
        assertNotNull(duration);
        assertEquals(1, duration.count());
    }

    @Test
    void recordsPublishedMetricsAfterSuccessfulSend() {
        PaymentResultOutboxRepository repository = mock(PaymentResultOutboxRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        OutboxMessage message = newMessage();

        when(repository.claimBatch(Duration.ofMinutes(1), 50)).thenReturn(List.of(message));
        when(kafkaTemplate.send("payment-results", message.orderId().toString(), message.payload()))
                .thenReturn(CompletableFuture.completedFuture(null));

        PaymentResultOutboxPublisher publisher = newPublisher(repository, kafkaTemplate, meterRegistry);
        publisher.publishPendingEvents();

        verify(repository).markPublished(message);
        Counter published = meterRegistry.find("payments.outbox.published")
                .tag("event_type", "PaymentSucceeded")
                .counter();
        assertNotNull(published);
        assertEquals(1.0, published.count());
        assertNull(meterRegistry.find("payments.outbox.publish.failures").counter());
    }

    @Test
    void stillCountsFailureWhenEventCannotBeReleased() {
        PaymentResultOutboxRepository repository = mock(PaymentResultOutboxRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        OutboxMessage message = newMessage();

        when(repository.claimBatch(Duration.ofMinutes(1), 50)).thenReturn(List.of(message));
        when(kafkaTemplate.send("payment-results", message.orderId().toString(), message.payload()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka down")));
        when(repository.releaseForRetry(eq(message), any(Duration.class), any())).thenReturn(0);

        newPublisher(repository, kafkaTemplate, meterRegistry).publishPendingEvents();

        assertEquals(1.0, meterRegistry.find("payments.outbox.publish.failures")
                .tag("error_type", "RuntimeException").counter().count());
    }

    @Test
    void releasesForRetryWithBackoffForAttempts() {
        PaymentResultOutboxRepository repository = mock(PaymentResultOutboxRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        OutboxMessage message = new OutboxMessage(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "PaymentSucceeded",
                "{}",
                3,
                UUID.randomUUID()
        );

        when(repository.claimBatch(Duration.ofMinutes(1), 50)).thenReturn(List.of(message));
        when(kafkaTemplate.send("payment-results", message.orderId().toString(), message.payload()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka down")));
        when(repository.releaseForRetry(eq(message), any(Duration.class), any())).thenReturn(1);

        newPublisher(repository, kafkaTemplate, meterRegistry).publishPendingEvents();

        ArgumentCaptor<Duration> delay = ArgumentCaptor.forClass(Duration.class);
        verify(repository).releaseForRetry(eq(message), delay.capture(), any());
        // base 1s doubled twice for attempt 3
        assertEquals(Duration.ofSeconds(4), delay.getValue());
    }

    @Test
    void stopsPublishingAndRestoresInterruptFlagWhenInterrupted() {
        PaymentResultOutboxRepository repository = mock(PaymentResultOutboxRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        OutboxMessage first = newMessage();
        OutboxMessage second = newMessage();

        when(repository.claimBatch(Duration.ofMinutes(1), 50)).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(any(), any(), any())).thenReturn(futureThrowingInterrupt());

        try {
            newPublisher(repository, kafkaTemplate, meterRegistry).publishPendingEvents();

            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }

        verify(repository).releaseForRetry(eq(first), any(Duration.class), any());
        verify(repository, never()).releaseForRetry(eq(second), any(Duration.class), any());
    }

    private OutboxMessage newMessage() {
        return new OutboxMessage(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "PaymentSucceeded",
                "{\"eventType\":\"PaymentSucceeded\"}",
                1,
                UUID.randomUUID()
        );
    }

    private CompletableFuture<SendResult<String, String>> futureThrowingInterrupt() {
        return new CompletableFuture<>() {
            @Override
            public SendResult<String, String> get(long timeout, TimeUnit unit) throws InterruptedException {
                throw new InterruptedException("interrupted");
            }
        };
    }

    private PaymentResultOutboxPublisher newPublisher(
            PaymentResultOutboxRepository repository,
            KafkaTemplate<String, String> kafkaTemplate,
            SimpleMeterRegistry meterRegistry
    ) {
        return new PaymentResultOutboxPublisher(
                repository,
                kafkaTemplate,
                new RetryPolicy(Duration.ofSeconds(1), Duration.ofSeconds(5)),
                meterRegistry,
                "payment-results",
                Duration.ofMinutes(1),
                50,
                Duration.ofSeconds(1)
        );
    }
}
