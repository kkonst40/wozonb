package com.example.product.config;

import com.example.product.application.PermanentInventoryEventException;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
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
    CommonErrorHandler paymentResultInventoryErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            MeterRegistry meterRegistry,
            @Value("${app.kafka.topics.payment-results-dlt:payment-results.inventory.DLT}") String dltTopic
    ) {
        DeadLetterPublishingRecoverer dlt = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, exception) -> new TopicPartition(dltTopic, 0)
        );

        ConsumerRecordRecoverer recoverer = (record, exception) -> {
            try {
                dlt.accept(record, exception);
                meterRegistry.counter(
                        "products.inventory.dlt",
                        "error_type", classify(exception)
                ).increment();
            } catch (RuntimeException dltFailure) {
                meterRegistry.counter(
                        "products.inventory.dlt.failures",
                        "error_type", classify(exception)
                ).increment();
                throw dltFailure;
            }
        };

        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(5);
        backOff.setInitialInterval(1_000);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(30_000);

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(
                PermanentInventoryEventException.class,
                DeserializationException.class
        );
        handler.setCommitRecovered(true);
        return handler;
    }

    private String classify(Exception exception) {
        if (exception instanceof PermanentInventoryEventException) {
            return "permanent";
        }
        if (exception instanceof DeserializationException) {
            return "deserialization";
        }
        if (exception instanceof DataAccessException) {
            return "data_access";
        }
        return "other";
    }
}
