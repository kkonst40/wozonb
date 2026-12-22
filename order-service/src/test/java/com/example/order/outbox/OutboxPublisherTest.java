package com.example.order.outbox;

import com.example.order.domain.OrderStatus;
import com.example.order.repository.OrderRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OutboxPublisherTest {

    @Test
    void recordsFailureAndKeepsEventUnpublishedWhenKafkaSendFails() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        OutboxDeadLetterService deadLetterService = mock(OutboxDeadLetterService.class);
        OrderRepository orderRepository = mock(OrderRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        OutboxEventEntity event = newOutboxEvent(eventId, orderId);

        when(orderRepository.findStatusById(orderId)).thenReturn(Optional.of(OrderStatus.PENDING));
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(event));
        when(kafkaTemplate.send("order-events", orderId.toString(), event.getPayload()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka down")));

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository,
                deadLetterService,
                orderRepository,
                kafkaTemplate,
                transactionTemplate,
                meterRegistry
        );

        publisher.publishPendingEvents();

        verify(outboxEventRepository).recordFailure(eq(eventId), any(), contains("kafka down"), any(Instant.class));
        verify(outboxEventRepository, never()).markPublished(any(), any(), any());

        Counter failures = meterRegistry.find("orders.outbox.publish.failures")
                .tag("event_type", "OrderCreated")
                .tag("error_type", "RuntimeException")
                .counter();
        assertNotNull(failures);
        assertEquals(1.0, failures.count());
        assertNull(meterRegistry.find("orders.outbox.published").counter());

        Timer duration = meterRegistry.find("orders.outbox.publish.duration")
                .tag("event_type", "OrderCreated")
                .timer();
        assertNotNull(duration);
        assertEquals(1, duration.count());
    }

    @Test
    void recordsPublishedCounterAndDurationAfterSuccessfulSend() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        OutboxDeadLetterService deadLetterService = mock(OutboxDeadLetterService.class);
        OrderRepository orderRepository = mock(OrderRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        OutboxEventEntity event = newOutboxEvent(eventId, orderId);

        when(orderRepository.findStatusById(orderId)).thenReturn(Optional.of(OrderStatus.PENDING));
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(event));
        when(outboxEventRepository.markPublished(eq(eventId), any(), any())).thenReturn(1);
        when(kafkaTemplate.send("order-events", orderId.toString(), event.getPayload()))
                .thenReturn(CompletableFuture.completedFuture(null));

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository,
                deadLetterService,
                orderRepository,
                kafkaTemplate,
                transactionTemplate,
                meterRegistry
        );

        publisher.publishPendingEvents();

        verify(outboxEventRepository).markPublished(eq(eventId), any(), any());
        Counter published = meterRegistry.find("orders.outbox.published")
                .tag("event_type", "OrderCreated")
                .counter();
        assertNotNull(published);
        assertEquals(1.0, published.count());
        assertNull(meterRegistry.find("orders.outbox.publish.failures").counter());
    }

    @Test
    void movesEventToDeadLetterAfterRetryWindow() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        OutboxDeadLetterService deadLetterService = mock(OutboxDeadLetterService.class);
        OrderRepository orderRepository = mock(OrderRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        OutboxEventEntity event = newOutboxEvent(eventId, orderId, Instant.now().minus(Duration.ofHours(2)));

        when(orderRepository.findStatusById(orderId)).thenReturn(Optional.of(OrderStatus.PENDING));
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(event));
        when(deadLetterService.move(eq(eventId), any(), contains("kafka down"))).thenReturn(true);
        when(kafkaTemplate.send("order-events", orderId.toString(), event.getPayload()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka down")));

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository,
                deadLetterService,
                orderRepository,
                kafkaTemplate,
                transactionTemplate,
                meterRegistry
        );

        publisher.publishPendingEvents();

        verify(deadLetterService).move(eq(eventId), any(), contains("kafka down"));
        verify(outboxEventRepository, never()).recordFailure(any(), any(), any(), any());
        assertEquals(1.0, meterRegistry.find("orders.outbox.dead_lettered").counter().count());
    }

    @Test
    void skipsAndDeletesOrderCreatedForNonPendingOrder() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        OutboxDeadLetterService deadLetterService = mock(OutboxDeadLetterService.class);
        OrderRepository orderRepository = mock(OrderRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        OutboxEventEntity event = newOutboxEvent(eventId, orderId);

        when(orderRepository.findStatusById(orderId)).thenReturn(Optional.of(OrderStatus.CANCELLED));
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(event));

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository,
                deadLetterService,
                orderRepository,
                kafkaTemplate,
                transactionTemplate,
                meterRegistry
        );

        publisher.publishPendingEvents();

        verify(kafkaTemplate, never()).send("order-events", orderId.toString(), event.getPayload());
        verify(outboxEventRepository).deleteUnpublished(eq(eventId), any());
        assertEquals(1.0, meterRegistry.find("orders.outbox.skipped_not_pending").counter().count());
    }

    @Test
    void interruptsBatchWhenKafkaSendIsInterrupted() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        OutboxEventEntity first = newOutboxEvent(UUID.randomUUID(), UUID.randomUUID());
        OutboxEventEntity second = newOutboxEvent(UUID.randomUUID(), UUID.randomUUID());
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(futureThrowingInterrupt());

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), pendingOrderRepository(),
                kafkaTemplate, transactionTemplate, meterRegistry);

        try {
            publisher.publishPendingEvents();

            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }

        verify(kafkaTemplate, times(1)).send(anyString(), anyString(), anyString());
        verify(outboxEventRepository).recordFailure(eq(first.getId()), any(), any(), any(Instant.class));
        verify(outboxEventRepository, never()).recordFailure(eq(second.getId()), any(), any(), any(Instant.class));
    }

    @Test
    void continuesBatchAfterRecordTooLargeException() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        OutboxEventEntity first = newOutboxEvent(UUID.randomUUID(), UUID.randomUUID());
        OutboxEventEntity second = newOutboxEvent(UUID.randomUUID(), UUID.randomUUID());
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new RecordTooLargeException("too large")));

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), pendingOrderRepository(),
                kafkaTemplate, transactionTemplate, meterRegistry);

        publisher.publishPendingEvents();

        verify(kafkaTemplate, times(2)).send(anyString(), anyString(), anyString());
        verify(outboxEventRepository).recordFailure(eq(first.getId()), any(), any(), any(Instant.class));
        verify(outboxEventRepository).recordFailure(eq(second.getId()), any(), any(), any(Instant.class));
    }

    @Test
    void stopsBatchAfterOtherKafkaException() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        OutboxEventEntity first = newOutboxEvent(UUID.randomUUID(), UUID.randomUUID());
        OutboxEventEntity second = newOutboxEvent(UUID.randomUUID(), UUID.randomUUID());
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new KafkaException("broker down")));

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), pendingOrderRepository(),
                kafkaTemplate, transactionTemplate, meterRegistry);

        publisher.publishPendingEvents();

        verify(kafkaTemplate, times(1)).send(anyString(), anyString(), anyString());
        verify(outboxEventRepository).recordFailure(eq(first.getId()), any(), any(), any(Instant.class));
        verify(outboxEventRepository, never()).recordFailure(eq(second.getId()), any(), any(), any(Instant.class));
    }

    @Test
    void stopsBatchAfterKafkaTimeout() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        OutboxEventEntity first = newOutboxEvent(UUID.randomUUID(), UUID.randomUUID());
        OutboxEventEntity second = newOutboxEvent(UUID.randomUUID(), UUID.randomUUID());
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(futureThrowingTimeout());

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), pendingOrderRepository(),
                kafkaTemplate, transactionTemplate, meterRegistry);

        publisher.publishPendingEvents();

        verify(kafkaTemplate, times(1)).send(anyString(), anyString(), anyString());
        verify(outboxEventRepository).recordFailure(eq(first.getId()), any(), any(), any(Instant.class));
        verify(outboxEventRepository, never()).recordFailure(eq(second.getId()), any(), any(), any(Instant.class));
    }

    @Test
    void continuesBatchAfterUnexpectedRuntimeExceptionFromSend() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        OutboxEventEntity first = newOutboxEvent(UUID.randomUUID(), UUID.randomUUID());
        OutboxEventEntity second = newOutboxEvent(UUID.randomUUID(), UUID.randomUUID());
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenThrow(new RuntimeException("boom"));

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), pendingOrderRepository(),
                kafkaTemplate, transactionTemplate, meterRegistry);

        publisher.publishPendingEvents();

        verify(kafkaTemplate, times(2)).send(anyString(), anyString(), anyString());
        verify(outboxEventRepository).recordFailure(eq(first.getId()), any(), contains("boom"), any(Instant.class));
        verify(outboxEventRepository).recordFailure(eq(second.getId()), any(), contains("boom"), any(Instant.class));
    }

    @Test
    void movesEventToDeadLetterWhenAttemptLimitIsReached() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        OutboxDeadLetterService deadLetterService = mock(OutboxDeadLetterService.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        OutboxEventEntity event = mock(OutboxEventEntity.class);
        when(event.getId()).thenReturn(eventId);
        when(event.getAggregateId()).thenReturn(orderId);
        when(event.getEventType()).thenReturn("OrderCreated");
        when(event.getPayload()).thenReturn("{}");
        when(event.getAttempts()).thenReturn(49);
        when(event.getCreatedAt()).thenReturn(Instant.now());
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka down")));
        when(deadLetterService.move(eq(eventId), any(), anyString())).thenReturn(true);

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, deadLetterService, pendingOrderRepository(),
                kafkaTemplate, transactionTemplate, meterRegistry);

        publisher.publishPendingEvents();

        verify(deadLetterService).move(eq(eventId), any(), contains("kafka down"));
        verify(outboxEventRepository, never()).recordFailure(any(), any(), any(), any());
        assertEquals(1.0, meterRegistry.find("orders.outbox.dead_lettered").counter().count());
    }

    @Test
    void recordsRetryWhenDeadLetterMoveReturnsFalse() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        OutboxDeadLetterService deadLetterService = mock(OutboxDeadLetterService.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        UUID eventId = UUID.randomUUID();
        OutboxEventEntity event = mock(OutboxEventEntity.class);
        stubPendingEvent(event, eventId);
        when(event.getAttempts()).thenReturn(49);
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka down")));
        when(deadLetterService.move(eq(eventId), any(), anyString())).thenReturn(false);

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, deadLetterService, pendingOrderRepository(),
                kafkaTemplate, transactionTemplate, meterRegistry);

        publisher.publishPendingEvents();

        verify(outboxEventRepository).recordFailure(eq(eventId), any(), any(), any(Instant.class));
        assertEquals(1.0, meterRegistry.find("orders.outbox.publish.failures").counter().count());
    }

    @Test
    void recordsRetryWhenDeadLetterMoveThrows() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        OutboxDeadLetterService deadLetterService = mock(OutboxDeadLetterService.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        UUID eventId = UUID.randomUUID();
        OutboxEventEntity event = mock(OutboxEventEntity.class);
        stubPendingEvent(event, eventId);
        when(event.getAttempts()).thenReturn(49);
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka down")));
        when(deadLetterService.move(eq(eventId), any(), anyString())).thenThrow(new RuntimeException("dlq down"));

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, deadLetterService, pendingOrderRepository(),
                kafkaTemplate, transactionTemplate, meterRegistry);

        publisher.publishPendingEvents();

        verify(outboxEventRepository).recordFailure(eq(eventId), any(), any(), any(Instant.class));
    }

    @Test
    void doesNotCountPublishedWhenMarkPublishedUpdatesNoRow() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        UUID eventId = UUID.randomUUID();
        OutboxEventEntity event = newOutboxEvent(eventId, UUID.randomUUID());
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));
        when(outboxEventRepository.markPublished(eq(eventId), any(), any())).thenReturn(0);

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), pendingOrderRepository(),
                kafkaTemplate, transactionTemplate, meterRegistry);

        publisher.publishPendingEvents();

        verify(outboxEventRepository).markPublished(eq(eventId), any(), any());
        assertNull(meterRegistry.find("orders.outbox.published").counter());
    }

    @Test
    void doesNothingWhenClaimReturnsNull() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        when(transactionTemplate.execute(ArgumentMatchers.<TransactionCallback<Object>>any()))
                .thenReturn(null);

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), mock(OrderRepository.class),
                kafkaTemplate, transactionTemplate, new SimpleMeterRegistry());

        publisher.publishPendingEvents();

        verifyNoInteractions(kafkaTemplate);
        verifyNoInteractions(outboxEventRepository);
    }

    @Test
    void skipsOrderCreatedEventWhenOrderNoLongerExists() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        OrderRepository orderRepository = mock(OrderRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        OutboxEventEntity event = newOutboxEvent(eventId, orderId);
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(event));
        when(orderRepository.findStatusById(orderId)).thenReturn(Optional.empty());

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), orderRepository,
                kafkaTemplate, transactionTemplate, meterRegistry);

        publisher.publishPendingEvents();

        verify(kafkaTemplate, never()).send(anyString(), anyString(), anyString());
        verify(outboxEventRepository).deleteUnpublished(eq(eventId), any());
        assertEquals(1.0, meterRegistry.find("orders.outbox.skipped_not_pending").counter().count());
    }

    @Test
    void publishesNonOrderCreatedEventWithoutCheckingOrderStatus() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        OrderRepository orderRepository = mock(OrderRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        UUID eventId = UUID.randomUUID();
        OutboxEventEntity event = new OutboxEventEntity(
                eventId, "Order", UUID.randomUUID(), "SomethingElse", "{}", Instant.now());
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), orderRepository,
                kafkaTemplate, transactionTemplate, meterRegistry);

        publisher.publishPendingEvents();

        verify(kafkaTemplate).send(anyString(), anyString(), anyString());
        verifyNoInteractions(orderRepository);
    }

    @Test
    void rejectsInvalidConfiguration() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

        assertThrows(IllegalArgumentException.class, () -> new OutboxPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), mock(OrderRepository.class),
                kafkaTemplate, transactionTemplate, meterRegistry, "order-events", 0,
                Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(5),
                Duration.ofHours(1), 50, Duration.ofMinutes(1)));
        assertThrows(IllegalArgumentException.class, () -> new OutboxPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), mock(OrderRepository.class),
                kafkaTemplate, transactionTemplate, meterRegistry, "order-events", 100,
                Duration.ZERO, Duration.ofSeconds(1), Duration.ofSeconds(5),
                Duration.ofHours(1), 50, Duration.ofMinutes(1)));
        assertThrows(IllegalArgumentException.class, () -> new OutboxPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), mock(OrderRepository.class),
                kafkaTemplate, transactionTemplate, meterRegistry, "order-events", 100,
                Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofSeconds(1),
                Duration.ofHours(1), 50, Duration.ofMinutes(1)));
        assertThrows(IllegalArgumentException.class, () -> new OutboxPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), mock(OrderRepository.class),
                kafkaTemplate, transactionTemplate, meterRegistry, "order-events", 100,
                Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(5),
                Duration.ZERO, 50, Duration.ofMinutes(1)));
        assertThrows(IllegalArgumentException.class, () -> new OutboxPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), mock(OrderRepository.class),
                kafkaTemplate, transactionTemplate, meterRegistry, "order-events", 100,
                Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(5),
                Duration.ofHours(1), 0, Duration.ofMinutes(1)));
        assertThrows(IllegalArgumentException.class, () -> new OutboxPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), mock(OrderRepository.class),
                kafkaTemplate, transactionTemplate, meterRegistry, "order-events", 100,
                Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(5),
                Duration.ofHours(1), 50, Duration.ZERO));
    }

    @Test
    void schedulesRetryWithExponentialBackoff() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        UUID eventId = UUID.randomUUID();
        OutboxEventEntity event = mock(OutboxEventEntity.class);
        stubPendingEvent(event, eventId);
        when(event.getAttempts()).thenReturn(2);
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenThrow(new RuntimeException("boom"));

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), pendingOrderRepository(),
                kafkaTemplate, transactionTemplate, meterRegistry);

        Instant before = Instant.now();
        publisher.publishPendingEvents();

        ArgumentCaptor<Instant> nextAttempt = ArgumentCaptor.forClass(Instant.class);
        verify(outboxEventRepository).recordFailure(eq(eventId), any(), any(), nextAttempt.capture());
        Duration delay = Duration.between(before, nextAttempt.getValue());
        assertTrue(delay.compareTo(Duration.ofSeconds(15)) >= 0, "backoff should be at least 15s");
        assertTrue(delay.compareTo(Duration.ofSeconds(25)) <= 0, "backoff should be at most 25s");
    }

    @Test
    void usesClassNameWhenFailureMessageIsNull() {
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        stubTransactions(transactionTemplate);

        OutboxEventEntity event = newOutboxEvent(UUID.randomUUID(), UUID.randomUUID());
        when(outboxEventRepository.findPendingBatch(eq(100), anyLong())).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenThrow(new RuntimeException());

        OutboxPublisher publisher = newPublisher(
                outboxEventRepository, mock(OutboxDeadLetterService.class), pendingOrderRepository(),
                kafkaTemplate, transactionTemplate, meterRegistry);

        publisher.publishPendingEvents();

        verify(outboxEventRepository).recordFailure(eq(event.getId()), any(), eq("RuntimeException"), any(Instant.class));
    }

    private OrderRepository pendingOrderRepository() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        when(orderRepository.findStatusById(any())).thenReturn(Optional.of(OrderStatus.PENDING));
        return orderRepository;
    }

    private void stubPendingEvent(OutboxEventEntity event, UUID eventId) {
        when(event.getId()).thenReturn(eventId);
        when(event.getAggregateId()).thenReturn(UUID.randomUUID());
        when(event.getEventType()).thenReturn("OrderCreated");
        when(event.getPayload()).thenReturn("{}");
        when(event.getCreatedAt()).thenReturn(Instant.now());
    }

    private CompletableFuture<SendResult<String, String>> futureThrowingInterrupt() {
        return new CompletableFuture<>() {
            @Override
            public SendResult<String, String> get(long timeout, TimeUnit unit) throws InterruptedException {
                throw new InterruptedException("interrupted");
            }
        };
    }

    private CompletableFuture<SendResult<String, String>> futureThrowingTimeout() {
        return new CompletableFuture<>() {
            @Override
            public SendResult<String, String> get(long timeout, TimeUnit unit) throws TimeoutException {
                throw new TimeoutException("timed out");
            }
        };
    }

    private OutboxEventEntity newOutboxEvent(UUID eventId, UUID orderId) {
        return newOutboxEvent(eventId, orderId, Instant.now());
    }

    private OutboxEventEntity newOutboxEvent(UUID eventId, UUID orderId, Instant createdAt) {
        return new OutboxEventEntity(
                eventId,
                "Order",
                orderId,
                "OrderCreated",
                "{\"eventId\":\"" + eventId + "\"}",
                createdAt
        );
    }

    private OutboxPublisher newPublisher(
            OutboxEventRepository outboxEventRepository,
            OutboxDeadLetterService deadLetterService,
            OrderRepository orderRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            TransactionTemplate transactionTemplate,
            SimpleMeterRegistry meterRegistry
    ) {
        return new OutboxPublisher(
                outboxEventRepository,
                deadLetterService,
                orderRepository,
                kafkaTemplate,
                transactionTemplate,
                meterRegistry,
                "order-events",
                100,
                Duration.ofSeconds(1),
                Duration.ofSeconds(5),
                Duration.ofMinutes(5),
                Duration.ofHours(1),
                50,
                Duration.ofMinutes(1)
        );
    }

    private void stubTransactions(TransactionTemplate transactionTemplate) {
        when(transactionTemplate.execute(ArgumentMatchers.<TransactionCallback<Object>>any()))
                .thenAnswer(invocation -> invocation
                        .<TransactionCallback<Object>>getArgument(0)
                        .doInTransaction(null));
        doAnswer(invocation -> {
            Consumer<TransactionStatus> action = invocation.getArgument(0);
            action.accept(null);
            return null;
        }).when(transactionTemplate)
                .executeWithoutResult(ArgumentMatchers.<Consumer<TransactionStatus>>any());
    }
}
