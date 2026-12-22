package com.example.order.messaging.listener;

import com.example.order.application.PaymentResultHandler;
import com.example.order.application.PermanentPaymentResultException;
import com.example.order.messaging.contract.PaymentResultEvent;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Component
public class PaymentResultListener {

    private final JsonMapper jsonMapper;
    private final PaymentResultHandler paymentResultHandler;

    public PaymentResultListener(JsonMapper jsonMapper, PaymentResultHandler paymentResultHandler) {
        this.jsonMapper = jsonMapper;
        this.paymentResultHandler = paymentResultHandler;
    }

    @KafkaListener(topics = "${app.kafka.topics.payment-results:payment-results}")
    public void onPaymentResult(ConsumerRecord<String, String> record) {
        PaymentResultEvent event;
        try {
            event = jsonMapper.readValue(record.value(), PaymentResultEvent.class);
        } catch (JacksonException exception) {
            throw new PermanentPaymentResultException("Invalid payment result JSON", exception);
        }
        if (event != null
                && event.orderId() != null
                && (record.key() == null || !event.orderId().toString().equals(record.key()))) {
            throw new PermanentPaymentResultException(
                    "Payment result key does not match orderId"
            );
        }
        paymentResultHandler.handle(event);
    }
}
