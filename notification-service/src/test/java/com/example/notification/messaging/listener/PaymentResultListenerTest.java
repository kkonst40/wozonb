package com.example.notification.messaging.listener;

import com.example.notification.application.PaymentResultHandler;
import com.example.notification.messaging.NotificationEventFixtures;
import com.example.notification.messaging.contract.PaymentResultEvent;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class PaymentResultListenerTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final PaymentResultHandler handler = mock(PaymentResultHandler.class);
    private final PaymentResultListener listener = new PaymentResultListener(jsonMapper, handler);

    @Test
    void deserializesValidEventAndDelegatesToHandler() {
        UUID eventId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = NotificationEventFixtures.paymentSucceededMessage(
                eventId,
                paymentId,
                orderId
        );

        listener.consume(record(orderId.toString(), message));

        ArgumentCaptor<PaymentResultEvent> eventCaptor =
                ArgumentCaptor.forClass(PaymentResultEvent.class);
        verify(handler).handle(eventCaptor.capture(), eq(message));
        assertEquals(eventId, eventCaptor.getValue().eventId());
        assertEquals(paymentId, eventCaptor.getValue().paymentId());
        assertEquals(orderId, eventCaptor.getValue().orderId());
        assertEquals("SUCCEEDED", eventCaptor.getValue().status());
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
    void rejectsMissingEnvelopeFields() {
        UUID eventId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = NotificationEventFixtures.paymentSucceededMessage(
                eventId,
                paymentId,
                orderId
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> listener.consume(record(
                        orderId.toString(),
                        message.replace(
                                "\"eventId\": \"" + eventId + "\"",
                                "\"eventId\": null"
                        )
                ))
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> listener.consume(record(
                        orderId.toString(),
                        message.replace(
                                "\"paymentId\": \"" + paymentId + "\"",
                                "\"paymentId\": null"
                        )
                ))
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> listener.consume(record(
                        orderId.toString(),
                        message.replace(
                                "\"occurredAt\": \"2026-11-28T16:55:00Z\"",
                                "\"occurredAt\": null"
                        )
                ))
        );
        verifyNoInteractions(handler);
    }

    @Test
    void rejectsEventWhoseKafkaKeyDoesNotMatchOrderId() {
        UUID orderId = UUID.randomUUID();
        String message = NotificationEventFixtures.paymentSucceededMessage(
                UUID.randomUUID(),
                UUID.randomUUID(),
                orderId
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> listener.consume(record(UUID.randomUUID().toString(), message))
        );
        verifyNoInteractions(handler);
    }

    private ConsumerRecord<String, String> record(String key, String value) {
        return new ConsumerRecord<>("payment-results", 0, 0, key, value);
    }
}
