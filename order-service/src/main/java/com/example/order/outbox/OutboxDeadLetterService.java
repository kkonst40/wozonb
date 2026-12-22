package com.example.order.outbox;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class OutboxDeadLetterService {

    private final OutboxEventRepository outboxEventRepository;
    private final OutboxDeadLetterRepository deadLetterRepository;

    public OutboxDeadLetterService(
            OutboxEventRepository outboxEventRepository,
            OutboxDeadLetterRepository deadLetterRepository
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.deadLetterRepository = deadLetterRepository;
    }

    @Transactional
    public boolean move(UUID eventId, UUID claimToken, String error) {
        OutboxEventEntity event = outboxEventRepository.findById(eventId).orElse(null);
        if (event == null || event.getPublishedAt() != null) {
            return false;
        }
        if (!java.util.Objects.equals(claimToken, event.getClaimToken())) {
            return false;
        }
        deadLetterRepository.save(new OutboxDeadLetterEntity(
                event.getId(),
                event.getAggregateType(),
                event.getAggregateId(),
                event.getEventType(),
                event.getPayload(),
                event.getCreatedAt(),
                Instant.now(),
                event.getAttempts() + 1,
                error
        ));
        outboxEventRepository.delete(event);
        return true;
    }
}
