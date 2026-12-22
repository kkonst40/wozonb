package com.example.notification.outbox;

import com.example.notification.domain.RetryPolicy;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.common.KafkaException;
import org.junit.jupiter.api.Test;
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

class NotificationOutboxPublisherTest {

    @Test
    void recordsPublishedMetricsAfterSuccessfulSend() {
        NotificationOutboxRepository repository = mock(NotificationOutboxRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        OutboxMessage message = message();

        when(repository.claimBatch(Duration.ofMinutes(1), 50)).thenReturn(List.of(message));
        when(kafkaTemplate.send("notification-events", message.orderId().toString(), message.payload()))
                .thenReturn(CompletableFuture.completedFuture(null));

        publisher(repository, kafkaTemplate, meterRegistry).publishPendingEvents();

        verify(repository).markPublished(message);
        Counter published = meterRegistry.find("notifications.outbox.published")
                .tag("event_type", "NotificationAccepted").counter();
        assertNotNull(published);
        assertEquals(1.0, published.count());
        assertNull(meterRegistry.find("notifications.outbox.publish.failures").counter());
    }

    @Test
    void releasesEventForRetryAndRecordsFailureMetrics() {
        NotificationOutboxRepository repository = mock(NotificationOutboxRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        OutboxMessage message = message();

        when(repository.claimBatch(Duration.ofMinutes(1), 50)).thenReturn(List.of(message));
        when(kafkaTemplate.send("notification-events", message.orderId().toString(), message.payload()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka down")));
        when(repository.releaseForRetry(eq(message), any(Duration.class), contains("kafka down")))
                .thenReturn(1);

        publisher(repository, kafkaTemplate, meterRegistry).publishPendingEvents();

        verify(repository).releaseForRetry(eq(message), any(Duration.class), contains("kafka down"));
        verify(repository, never()).markPublished(any());
        Counter failures = meterRegistry.find("notifications.outbox.publish.failures")
                .tag("event_type", "NotificationAccepted")
                .tag("error_type", "RuntimeException").counter();
        assertNotNull(failures);
        assertEquals(1.0, failures.count());
        Timer duration = meterRegistry.find("notifications.outbox.publish.duration")
                .tag("event_type", "NotificationAccepted").timer();
        assertNotNull(duration);
        assertEquals(1, duration.count());
    }

    @Test
    void releasesEventForRetryWhenKafkaSendThrowsSynchronously() {
        NotificationOutboxRepository repository = mock(NotificationOutboxRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        OutboxMessage message = message();

        when(repository.claimBatch(Duration.ofMinutes(1), 50)).thenReturn(List.of(message));
        when(kafkaTemplate.send("notification-events", message.orderId().toString(), message.payload()))
                .thenThrow(new KafkaException("broker unavailable"));
        when(repository.releaseForRetry(eq(message), any(Duration.class), contains("broker unavailable")))
                .thenReturn(1);

        publisher(repository, kafkaTemplate, meterRegistry).publishPendingEvents();

        verify(repository).releaseForRetry(
                eq(message),
                any(Duration.class),
                contains("broker unavailable")
        );
        verify(repository, never()).markPublished(any());
        Counter failures = meterRegistry.find("notifications.outbox.publish.failures")
                .tag("event_type", "NotificationAccepted")
                .tag("error_type", "KafkaException").counter();
        assertNotNull(failures);
        assertEquals(1.0, failures.count());
    }

    @Test
    void stillCountsFailureWhenEventCannotBeReleased() {
        NotificationOutboxRepository repository = mock(NotificationOutboxRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        OutboxMessage message = message();

        when(repository.claimBatch(Duration.ofMinutes(1), 50)).thenReturn(List.of(message));
        when(kafkaTemplate.send("notification-events", message.orderId().toString(), message.payload()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka down")));
        when(repository.releaseForRetry(eq(message), any(Duration.class), any()))
                .thenReturn(0);

        publisher(repository, kafkaTemplate, meterRegistry).publishPendingEvents();

        assertEquals(1.0, meterRegistry.find("notifications.outbox.publish.failures")
                .tag("error_type", "RuntimeException").counter().count());
    }

    @Test
    void stopsPublishingAndRestoresInterruptFlagWhenInterrupted() {
        NotificationOutboxRepository repository = mock(NotificationOutboxRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        OutboxMessage first = message();
        OutboxMessage second = message();

        when(repository.claimBatch(Duration.ofMinutes(1), 50)).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(any(), any(), any())).thenReturn(futureThrowingInterrupt());

        try {
            publisher(repository, kafkaTemplate, meterRegistry).publishPendingEvents();

            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }

        verify(repository).releaseForRetry(eq(first), any(Duration.class), any());
        verify(repository, never()).releaseForRetry(eq(second), any(Duration.class), any());
    }

    private NotificationOutboxPublisher publisher(
            NotificationOutboxRepository repository,
            KafkaTemplate<String, String> kafkaTemplate,
            SimpleMeterRegistry meterRegistry
    ) {
        return new NotificationOutboxPublisher(
                repository,
                kafkaTemplate,
                new RetryPolicy(Duration.ofSeconds(1), Duration.ofSeconds(5)),
                meterRegistry,
                "notification-events",
                Duration.ofMinutes(1),
                50,
                Duration.ofSeconds(1)
        );
    }

    private OutboxMessage message() {
        return new OutboxMessage(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "NotificationAccepted",
                "{\"eventType\":\"NotificationAccepted\"}",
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
}
