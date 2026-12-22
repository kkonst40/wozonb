package com.example.notification.messaging.listener;

import com.example.notification.application.OrderCreatedHandler;
import com.example.notification.messaging.contract.OrderEvent;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Component
public class OrderEventListener {

    private static final Logger logger = LoggerFactory.getLogger(OrderEventListener.class);

    private final JsonMapper jsonMapper;
    private final OrderCreatedHandler orderCreatedHandler;

    public OrderEventListener(JsonMapper jsonMapper, OrderCreatedHandler orderCreatedHandler) {
        this.jsonMapper = jsonMapper;
        this.orderCreatedHandler = orderCreatedHandler;
    }

    @KafkaListener(topics = "${app.kafka.topics.order-events:order-events}")
    public void consume(ConsumerRecord<String, String> record) {
        OrderEvent event;
        try {
            event = jsonMapper.readValue(record.value(), OrderEvent.class);
        } catch (JacksonException exception) {
            throw new IllegalArgumentException("Invalid order event JSON", exception);
        }

        validateEnvelope(record, event);
        orderCreatedHandler.handle(event, record.value());
        logger.debug("Processed order event {}", event.eventId());
    }

    private void validateEnvelope(ConsumerRecord<String, String> record, OrderEvent event) {
        if (event.eventId() == null
                || !"OrderCreated".equals(event.eventType())
                || !"Order".equals(event.aggregateType())
                || event.aggregateId() == null
                || event.createdAt() == null
                || event.payload() == null) {
            throw new IllegalArgumentException("Invalid OrderCreated event envelope");
        }
        if (!event.aggregateId().equals(event.payload().id())
                || !event.aggregateId().toString().equals(record.key())) {
            throw new IllegalArgumentException("Invalid OrderCreated event key");
        }
    }
}
