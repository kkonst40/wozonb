package com.example.notification.messaging;

import com.example.notification.TestcontainersConfiguration;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.outbox.poll-interval=1h"
})
class NotificationDltIntegrationTest {

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private KafkaConnectionDetails kafkaConnectionDetails;

    @Test
    void malformedOrderEventGoesToOrderEventsDlt() throws Exception {
        UUID orderId = UUID.randomUUID();
        String payload = "{not-json";

        kafkaTemplate.send("order-events", orderId.toString(), payload)
                .get(10, TimeUnit.SECONDS);

        assertDltContains("order-events.notification.DLT", orderId.toString(), payload);
    }

    @Test
    void malformedPaymentResultGoesToPaymentResultsDlt() throws Exception {
        UUID orderId = UUID.randomUUID();
        String payload = "{not-json";

        kafkaTemplate.send("payment-results", orderId.toString(), payload)
                .get(10, TimeUnit.SECONDS);

        assertDltContains("payment-results.notification.DLT", orderId.toString(), payload);
    }

    private void assertDltContains(String topic, String key, String value) {
        Properties properties = new Properties();
        properties.put(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                String.join(",", kafkaConnectionDetails.getBootstrapServers())
        );
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "notification-dlt-test-" + UUID.randomUUID());
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            consumer.subscribe(List.of(topic));
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                boolean found = false;
                for (var record : records.records(topic)) {
                    if (key.equals(record.key()) && value.equals(record.value())) {
                        found = true;
                        break;
                    }
                }
                assertTrue(found, "Expected DLT record with key " + key + " in " + topic);
            });
        }
    }
}
