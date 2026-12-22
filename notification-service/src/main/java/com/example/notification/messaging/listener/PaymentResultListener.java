package com.example.notification.messaging.listener;

import com.example.notification.application.PaymentResultHandler;
import com.example.notification.messaging.contract.PaymentResultEvent;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Component
public class PaymentResultListener {

    private static final Logger logger = LoggerFactory.getLogger(PaymentResultListener.class);

    private final JsonMapper jsonMapper;
    private final PaymentResultHandler paymentResultHandler;

    public PaymentResultListener(JsonMapper jsonMapper, PaymentResultHandler paymentResultHandler) {
        this.jsonMapper = jsonMapper;
        this.paymentResultHandler = paymentResultHandler;
    }

    @KafkaListener(topics = "${app.kafka.topics.payment-results:payment-results}")
    public void consume(ConsumerRecord<String, String> record) {
        PaymentResultEvent event;
        try {
            event = jsonMapper.readValue(record.value(), PaymentResultEvent.class);
        } catch (JacksonException exception) {
            throw new IllegalArgumentException("Invalid payment result JSON", exception);
        }

        validateEnvelope(record, event);
        paymentResultHandler.handle(event, record.value());
        logger.debug("Processed payment result event {}", event.eventId());
    }

    private void validateEnvelope(ConsumerRecord<String, String> record, PaymentResultEvent event) {
        if (event.eventId() == null
                || event.paymentId() == null
                || event.orderId() == null
                || event.occurredAt() == null) {
            throw new IllegalArgumentException("Invalid PaymentResult event envelope");
        }
        if (!event.orderId().toString().equals(record.key())) {
            throw new IllegalArgumentException("Invalid PaymentResult event key");
        }
    }
}
