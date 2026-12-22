package com.example.notification.messaging;

import com.example.notification.TestcontainersConfiguration;
import com.example.notification.messaging.listener.OrderEventListener;
import com.example.notification.messaging.listener.PaymentResultListener;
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
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.outbox.poll-interval=1h"
})
class NotificationListenersIntegrationTest {

    @Autowired
    private OrderEventListener orderEventListener;

    @Autowired
    private PaymentResultListener paymentResultListener;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    void consumesOrderCreatedEventFromKafka() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(
                eventId,
                orderId,
                UUID.randomUUID()
        );

        kafkaTemplate.send("order-events", orderId.toString(), message)
                .get(10, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertEquals(
                    1,
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM order_recipients WHERE order_id = ?",
                            Integer.class,
                            orderId
                    )
            );
            assertEquals(
                    1,
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM notifications WHERE source_event_id = ?",
                            Integer.class,
                            eventId
                    )
            );
        });
    }

    @Test
    void consumesPaymentResultEventFromKafka() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = NotificationEventFixtures.paymentSucceededMessage(
                eventId,
                paymentId,
                orderId
        );

        kafkaTemplate.send("payment-results", orderId.toString(), message)
                .get(10, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertEquals(
                        1,
                        jdbcTemplate.queryForObject(
                                "SELECT COUNT(*) FROM notifications WHERE source_event_id = ?",
                                Integer.class,
                                eventId
                        )
                )
        );
    }

    @Test
    void rejectsMalformedOrderEvent() {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "order-events",
                0,
                0,
                UUID.randomUUID().toString(),
                "{not-json}"
        );

        assertThrows(IllegalArgumentException.class, () -> orderEventListener.consume(record));
    }

    @Test
    void rejectsPaymentResultWithMismatchedKafkaKey() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = NotificationEventFixtures.paymentSucceededMessage(
                eventId,
                UUID.randomUUID(),
                orderId
        );
        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "payment-results",
                0,
                0,
                UUID.randomUUID().toString(),
                message
        );

        assertThrows(IllegalArgumentException.class, () -> paymentResultListener.consume(record));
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
