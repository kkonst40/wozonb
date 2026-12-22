package com.example.notification.config;

import com.example.notification.customer.PermanentCustomerDirectoryException;
import com.example.notification.gateway.PermanentNotificationException;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.serializer.DeserializationException;

@Configuration
public class KafkaConsumerErrorHandlingConfiguration {

    @Bean
    CommonErrorHandler notificationEventErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            MeterRegistry meterRegistry,
            @Value("${app.kafka.topics.order-events:order-events}") String orderEventsTopic,
            @Value("${app.kafka.topics.order-events-dlt:order-events.notification.DLT}") String orderEventsDltTopic,
            @Value("${app.kafka.topics.payment-results:payment-results}") String paymentResultsTopic,
            @Value("${app.kafka.topics.payment-results-dlt:payment-results.notification.DLT}")
            String paymentResultsDltTopic
    ) {
        DeadLetterPublishingRecoverer dlt = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, exception) -> new TopicPartition(
                        record.topic().equals(orderEventsTopic)
                                ? orderEventsDltTopic
                                : paymentResultsDltTopic,
                        0
                )
        );
        ConsumerRecordRecoverer recoverer = (record, exception) -> {
            dlt.accept(record, exception);
            meterRegistry.counter(
                    "notifications.inbound.dlt",
                    "topic", record.topic()
            ).increment();
        };

        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(5);
        backOff.setInitialInterval(1_000);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(30_000);

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(
                IllegalArgumentException.class,
                PermanentCustomerDirectoryException.class,
                PermanentNotificationException.class,
                DeserializationException.class
        );
        handler.setCommitRecovered(true);
        return handler;
    }
}
