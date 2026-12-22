package com.example.order.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

import java.util.Map;

@Configuration
public class KafkaTopicConfiguration {

    @Bean
    NewTopic orderEventsTopic(@Value("${app.kafka.topics.order-events:order-events}") String topic) {
        return TopicBuilder.name(topic)
                .partitions(1)
                .replicas(1)
                .build();
    }

    @Bean
    NewTopic paymentResultsDltTopic(
            @Value("${app.kafka.topics.payment-results-dlt:payment-results.DLT}") String topic
    ) {
        return TopicBuilder.name(topic)
                .partitions(1)
                .replicas(1)
                .configs(Map.of("retention.ms", "604800000"))
                .build();
    }
}
