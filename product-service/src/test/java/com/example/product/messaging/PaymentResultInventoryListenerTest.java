package com.example.product.messaging;

import com.example.product.application.PaymentResultInventoryHandler;
import com.example.product.application.PermanentInventoryEventException;
import com.example.product.messaging.contract.PaymentResultEvent;
import com.example.product.messaging.listener.PaymentResultInventoryListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class PaymentResultInventoryListenerTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final PaymentResultInventoryHandler handler = mock(PaymentResultInventoryHandler.class);
    private final PaymentResultInventoryListener listener =
            new PaymentResultInventoryListener(jsonMapper, handler);

    @Test
    void parsesValidRecordAndDelegatesToHandler() throws Exception {
        PaymentResultEvent event = event();

        listener.onPaymentResult(record(event.orderId().toString(),
                jsonMapper.writeValueAsString(event)));

        ArgumentCaptor<PaymentResultEvent> captor = ArgumentCaptor.forClass(PaymentResultEvent.class);
        verify(handler).handle(captor.capture());
        assertEquals(event.eventId(), captor.getValue().eventId());
        assertEquals(event.orderId(), captor.getValue().orderId());
        assertEquals("SUCCEEDED", captor.getValue().status());
    }

    @Test
    void rejectsInvalidJsonPermanently() {
        ConsumerRecord<String, String> record = record(UUID.randomUUID().toString(), "{not-json");

        assertThrows(
                PermanentInventoryEventException.class,
                () -> listener.onPaymentResult(record)
        );
        verifyNoInteractions(handler);
    }

    @Test
    void rejectsMissingOrBlankKeyPermanently() throws Exception {
        String value = jsonMapper.writeValueAsString(event());
        for (String key : new String[]{null, "", "   "}) {
            assertThrows(
                    PermanentInventoryEventException.class,
                    () -> listener.onPaymentResult(record(key, value))
            );
        }
        verifyNoInteractions(handler);
    }

    @Test
    void rejectsNonUuidKeyPermanently() throws Exception {
        String value = jsonMapper.writeValueAsString(event());

        assertThrows(
                PermanentInventoryEventException.class,
                () -> listener.onPaymentResult(record("not-a-uuid", value))
        );
        verifyNoInteractions(handler);
    }

    @Test
    void rejectsKeyThatDoesNotMatchPayloadOrderId() throws Exception {
        PaymentResultEvent event = event();
        String value = jsonMapper.writeValueAsString(event);

        assertThrows(
                PermanentInventoryEventException.class,
                () -> listener.onPaymentResult(record(UUID.randomUUID().toString(), value))
        );
        verifyNoInteractions(handler);
    }

    @Test
    void rejectsNullPayloadPermanently() {
        assertThrows(
                PermanentInventoryEventException.class,
                () -> listener.onPaymentResult(record(UUID.randomUUID().toString(), "null"))
        );
        verify(handler, never()).handle(any());
    }

    private ConsumerRecord<String, String> record(String key, String value) {
        return new ConsumerRecord<>("payment-results", 0, 0L, key, value);
    }

    private PaymentResultEvent event() {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                "PaymentSucceeded",
                UUID.randomUUID(),
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                UUID.randomUUID(),
                "SUCCEEDED",
                new BigDecimal("42.50"),
                "USD",
                "gateway-ref",
                null,
                Instant.now()
        );
    }
}
