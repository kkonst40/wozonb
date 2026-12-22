package com.example.order.messaging;

import com.example.order.TestcontainersConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "app.outbox.poll-interval=1h")
class PaymentResultDltIntegrationTest {

    private static final String DLT_TOPIC = "payment-results.DLT";

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private KafkaConnectionDetails kafkaConnectionDetails;

    @Test
    void invalidJsonGoesToDlt() throws Exception {
        UUID orderId = UUID.randomUUID();
        kafkaTemplate.send("payment-results", orderId.toString(), "not-json")
                .get(10, TimeUnit.SECONDS);

        assertDltContains(orderId.toString(), "not-json");
        assertTrue(dltCounter() > 0);
    }

    @Test
    void eventWithMismatchedKafkaKeyGoesToDlt() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID wrongKey = UUID.randomUUID();
        String event = """
                {
                  "eventId": "%s",
                  "eventType": "PaymentSucceeded",
                  "paymentId": "%s",
                  "orderId": "%s",
                  "customerId": "%s",
                  "status": "SUCCEEDED",
                  "amount": 12.50,
                  "currency": "USD",
                  "gatewayReference": "gw-test",
                  "failureReason": null,
                  "occurredAt": "2026-12-05T00:00:00Z"
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), orderId, UUID.randomUUID());

        kafkaTemplate.send("payment-results", wrongKey.toString(), event)
                .get(10, TimeUnit.SECONDS);

        assertDltContains(wrongKey.toString(), event);
    }

    @Test
    void unknownOrderGoesToDlt() throws Exception {
        UUID orderId = UUID.randomUUID();
        String event = """
                {
                  "eventId": "%s",
                  "eventType": "PaymentSucceeded",
                  "paymentId": "%s",
                  "orderId": "%s",
                  "customerId": "%s",
                  "status": "SUCCEEDED",
                  "amount": 12.50,
                  "currency": "USD",
                  "gatewayReference": "gw-test",
                  "failureReason": null,
                  "occurredAt": "2026-12-05T00:00:00Z"
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), orderId, UUID.randomUUID());

        kafkaTemplate.send("payment-results", orderId.toString(), event)
                .get(10, TimeUnit.SECONDS);

        assertDltContains(orderId.toString(), event);
    }

    private void assertDltContains(String key, String value) {
        Properties properties = new Properties();
        properties.put(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                String.join(",", kafkaConnectionDetails.getBootstrapServers())
        );
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "dlt-test-" + UUID.randomUUID());
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            consumer.subscribe(List.of(DLT_TOPIC));
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                boolean found = false;
                for (var record : records.records(DLT_TOPIC)) {
                    if (key.equals(record.key()) && value.equals(record.value())) {
                        found = true;
                        break;
                    }
                }
                assertTrue(found);
            });
        }
    }

    private double dltCounter() {
        var counter = meterRegistry.find("orders.payment.dlt").counter();
        return counter == null ? 0 : counter.count();
    }
}
