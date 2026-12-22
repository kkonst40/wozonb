package com.example.product.messaging.listener;

import com.example.product.application.PaymentResultInventoryHandler;
import com.example.product.application.PermanentInventoryEventException;
import com.example.product.messaging.contract.PaymentResultEvent;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

@Component
public class PaymentResultInventoryListener {

    private final JsonMapper jsonMapper;
    private final PaymentResultInventoryHandler paymentResultInventoryHandler;

    public PaymentResultInventoryListener(
            JsonMapper jsonMapper,
            PaymentResultInventoryHandler paymentResultInventoryHandler
    ) {
        this.jsonMapper = jsonMapper;
        this.paymentResultInventoryHandler = paymentResultInventoryHandler;
    }

    @KafkaListener(topics = "${app.kafka.topics.payment-results:payment-results}")
    public void onPaymentResult(ConsumerRecord<String, String> record) {
        PaymentResultEvent event;
        try {
            event = jsonMapper.readValue(record.value(), PaymentResultEvent.class);
        } catch (JacksonException exception) {
            throw new PermanentInventoryEventException("Invalid payment result JSON", exception);
        }
        validateKey(record.key(), event);
        paymentResultInventoryHandler.handle(event);
    }

    private void validateKey(String key, PaymentResultEvent event) {
        if (key == null || key.isBlank()) {
            throw new PermanentInventoryEventException("Payment result record has no key");
        }
        UUID keyOrderId;
        try {
            keyOrderId = UUID.fromString(key);
        } catch (IllegalArgumentException exception) {
            throw new PermanentInventoryEventException("Payment result record key is not a UUID", exception);
        }
        if (event == null || event.orderId() == null || !keyOrderId.equals(event.orderId())) {
            throw new PermanentInventoryEventException(
                    "Payment result record key does not match payload orderId"
            );
        }
    }
}
