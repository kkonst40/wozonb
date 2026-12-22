package com.example.payment.messaging;

import com.example.payment.TestcontainersConfiguration;
import com.example.payment.messaging.listener.OrderEventListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest
class OrderEventListenerIntegrationTest {

    @Autowired
    private OrderEventListener orderEventListener;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    void consumesOrderCreatedEventFromKafka() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = OrderEventFixtures.orderCreatedMessage(eventId, orderId);

        kafkaTemplate.send("order-events", orderId.toString(), message)
                .get(10, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertEquals(
                    1,
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM inbox_events WHERE event_id = ?",
                            Integer.class,
                            eventId
                    )
            );
            assertEquals(
                    1,
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM payments WHERE order_id = ?",
                            Integer.class,
                            orderId
                    )
            );
        });
    }

    @Test
    void rejectsMalformedOrderEvent() {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "order-events", 0, 0, UUID.randomUUID().toString(), "{not-json}"
        );

        assertThrows(IllegalArgumentException.class, () -> orderEventListener.consume(record));
    }

    @Test
    void rejectsEventWithMismatchedKafkaKey() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = OrderEventFixtures.orderCreatedMessage(eventId, orderId);
        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "order-events", 0, 0, UUID.randomUUID().toString(), message
        );

        assertThrows(IllegalArgumentException.class, () -> orderEventListener.consume(record));
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM inbox_events WHERE event_id = ?",
                        Integer.class,
                        eventId
                )
        );
    }

}
