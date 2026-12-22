package com.example.order.outbox;

import com.example.order.messaging.contract.OrderCreatedEvent;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Component
public class OutboxWriter {

    private final OutboxEventRepository outboxEventRepository;
    private final JsonMapper jsonMapper;

    public OutboxWriter(OutboxEventRepository outboxEventRepository, JsonMapper jsonMapper) {
        this.outboxEventRepository = outboxEventRepository;
        this.jsonMapper = jsonMapper;
    }

    public void write(OrderCreatedEvent event) {
        outboxEventRepository.save(new OutboxEventEntity(
                event.eventId(),
                event.aggregateType(),
                event.aggregateId(),
                event.eventType(),
                serialize(event),
                event.createdAt()
        ));
    }

    private String serialize(OrderCreatedEvent event) {
        try {
            return jsonMapper.writeValueAsString(event);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not serialize order created event", exception);
        }
    }
}
