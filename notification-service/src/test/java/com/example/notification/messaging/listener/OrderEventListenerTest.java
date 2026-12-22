package com.example.notification.messaging.listener;

import com.example.notification.application.OrderCreatedHandler;
import com.example.notification.messaging.NotificationEventFixtures;
import com.example.notification.messaging.contract.OrderEvent;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class OrderEventListenerTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final OrderCreatedHandler handler = mock(OrderCreatedHandler.class);
    private final OrderEventListener listener = new OrderEventListener(jsonMapper, handler);

    @Test
    void deserializesValidEventAndDelegatesToHandler() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(eventId, orderId, customerId);

        listener.consume(record(orderId.toString(), message));

        ArgumentCaptor<OrderEvent> eventCaptor = ArgumentCaptor.forClass(OrderEvent.class);
        verify(handler).handle(eventCaptor.capture(), eq(message));
        assertEquals(eventId, eventCaptor.getValue().eventId());
        assertEquals(orderId, eventCaptor.getValue().aggregateId());
        assertEquals(orderId, eventCaptor.getValue().payload().id());
        assertEquals(customerId, eventCaptor.getValue().payload().customerId());
    }

    @Test
    void rejectsMalformedJson() {
        assertThrows(
                IllegalArgumentException.class,
                () -> listener.consume(record(UUID.randomUUID().toString(), "{not-json}"))
        );
        verifyNoInteractions(handler);
    }

    @Test
    void rejectsUnexpectedEventTypeOrMissingEnvelopeFields() {
        UUID orderId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(
                UUID.randomUUID(),
                orderId,
                UUID.randomUUID()
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> listener.consume(record(
                        orderId.toString(),
                        message.replace("\"OrderCreated\"", "\"OrderUpdated\"")
                ))
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> listener.consume(record(
                        orderId.toString(),
                        message.replace("\"aggregateType\": \"Order\"", "\"aggregateType\": \"Payment\"")
                ))
        );
        verifyNoInteractions(handler);
    }

    @Test
    void rejectsEventWhoseAggregateIdDoesNotMatchPayloadId() {
        UUID orderId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(
                UUID.randomUUID(),
                orderId,
                UUID.randomUUID()
        ).replace("\"id\": \"" + orderId + "\"", "\"id\": \"" + UUID.randomUUID() + "\"");

        assertThrows(
                IllegalArgumentException.class,
                () -> listener.consume(record(orderId.toString(), message))
        );
        verifyNoInteractions(handler);
    }

    @Test
    void rejectsEventWhoseKafkaKeyDoesNotMatchOrderId() {
        UUID orderId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(
                UUID.randomUUID(),
                orderId,
                UUID.randomUUID()
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> listener.consume(record(UUID.randomUUID().toString(), message))
        );
        verifyNoInteractions(handler);
    }

    private ConsumerRecord<String, String> record(String key, String value) {
        return new ConsumerRecord<>("order-events", 0, 0, key, value);
    }
}
