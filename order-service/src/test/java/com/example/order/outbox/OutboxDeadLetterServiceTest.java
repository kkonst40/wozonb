package com.example.order.outbox;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxDeadLetterServiceTest {

    private final OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
    private final OutboxDeadLetterRepository deadLetterRepository = mock(OutboxDeadLetterRepository.class);
    private final OutboxDeadLetterService service =
            new OutboxDeadLetterService(outboxEventRepository, deadLetterRepository);

    @Test
    void returnsFalseWhenEventDoesNotExist() {
        UUID eventId = UUID.randomUUID();
        when(outboxEventRepository.findById(eventId)).thenReturn(Optional.empty());

        assertFalse(service.move(eventId, null, "error"));
        verify(deadLetterRepository, never()).save(any());
        verify(outboxEventRepository, never()).delete(any());
    }

    @Test
    void returnsFalseWhenClaimTokenIsStale() {
        UUID eventId = UUID.randomUUID();
        OutboxEventEntity event = mock(OutboxEventEntity.class);
        when(event.getClaimToken()).thenReturn(UUID.randomUUID());
        when(outboxEventRepository.findById(eventId)).thenReturn(Optional.of(event));

        assertFalse(service.move(eventId, UUID.randomUUID(), "error"));
        verify(deadLetterRepository, never()).save(any());
        verify(outboxEventRepository, never()).delete(any());
    }

    @Test
    void returnsFalseWhenEventWasAlreadyPublished() {
        UUID eventId = UUID.randomUUID();
        OutboxEventEntity published = mock(OutboxEventEntity.class);
        when(published.getPublishedAt()).thenReturn(Instant.now());
        when(outboxEventRepository.findById(eventId)).thenReturn(Optional.of(published));

        assertFalse(service.move(eventId, null, "error"));
        verify(deadLetterRepository, never()).save(any());
        verify(outboxEventRepository, never()).delete(any());
    }

    @Test
    void movesUnpublishedEventToDeadLetterWithIncrementedAttemptCount() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Instant createdAt = Instant.now().minusSeconds(120);
        OutboxEventEntity event = new OutboxEventEntity(
                eventId, "Order", orderId, "OrderCreated", "{\"id\":\"1\"}", createdAt);
        when(outboxEventRepository.findById(eventId)).thenReturn(Optional.of(event));

        assertTrue(service.move(eventId, null, "kafka down"));

        ArgumentCaptor<OutboxDeadLetterEntity> captor =
                ArgumentCaptor.forClass(OutboxDeadLetterEntity.class);
        verify(deadLetterRepository).save(captor.capture());
        OutboxDeadLetterEntity deadLetter = captor.getValue();
        assertEquals(eventId, ReflectionTestUtils.getField(deadLetter, "id"));
        assertEquals("Order", ReflectionTestUtils.getField(deadLetter, "aggregateType"));
        assertEquals(orderId, ReflectionTestUtils.getField(deadLetter, "aggregateId"));
        assertEquals("OrderCreated", ReflectionTestUtils.getField(deadLetter, "eventType"));
        assertEquals(createdAt, ReflectionTestUtils.getField(deadLetter, "createdAt"));
        assertEquals(1, ReflectionTestUtils.getField(deadLetter, "attempts"));
        assertEquals("kafka down", ReflectionTestUtils.getField(deadLetter, "lastError"));
        verify(outboxEventRepository).delete(event);
    }

    @Test
    void doesNotDeleteEventWhenDeadLetterInsertFails() {
        UUID eventId = UUID.randomUUID();
        OutboxEventEntity event = new OutboxEventEntity(
                eventId, "Order", UUID.randomUUID(), "OrderCreated", "{}", Instant.now());
        when(outboxEventRepository.findById(eventId)).thenReturn(Optional.of(event));
        doThrow(new RuntimeException("db down")).when(deadLetterRepository).save(any());

        assertThrows(RuntimeException.class, () -> service.move(eventId, null, "error"));

        verify(outboxEventRepository, never()).delete(any());
    }
}
