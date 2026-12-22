package com.example.order.messaging;

import com.example.order.TestcontainersConfiguration;
import com.example.order.catalog.StubProductCatalog;
import com.example.order.application.CreateOrderCommand;
import com.example.order.application.CreateOrderItemCommand;
import com.example.order.application.OrderResult;
import com.example.order.application.OrderService;
import com.example.order.messaging.listener.PaymentResultListener;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PaymentResultListenerIntegrationTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private PaymentResultListener paymentResultListener;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    void listenerDeserializesPaymentServiceContract() {
        OrderResult order = createTestOrder("USD");
        String message = paymentResultMessage(order, "SUCCEEDED", "PaymentSucceeded");

        paymentResultListener.onPaymentResult(
                new org.apache.kafka.clients.consumer.ConsumerRecord<>(
                        "payment-results", 0, 0, order.id().toString(), message
                )
        );

        assertEquals(
                "CONFIRMED",
                jdbcTemplate.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, order.id())
        );
    }

    @Test
    void consumesPaymentResultFromKafkaAndUpdatesOrder() throws Exception {
        OrderResult order = createTestOrder("USD");
        String message = paymentResultMessage(order, "SUCCEEDED", "PaymentSucceeded");

        kafkaTemplate.send("payment-results", order.id().toString(), message)
                .get(10, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertEquals(
                        "CONFIRMED",
                        jdbcTemplate.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, order.id())
                )
        );
    }

    private String paymentResultMessage(OrderResult order, String status, String eventType) {
        return """
                {
                  "eventId": "%s",
                  "eventType": "%s",
                  "paymentId": "%s",
                  "orderId": "%s",
                  "customerId": "%s",
                  "status": "%s",
                  "amount": 21.25,
                  "currency": "USD",
                  "gatewayReference": "stub-payment:test",
                  "failureReason": null,
                  "occurredAt": "2026-11-28T16:55:00Z"
                }
                """.formatted(
                UUID.randomUUID(),
                eventType,
                UUID.randomUUID(),
                order.id(),
                order.customerId(),
                status
        );
    }

    @Test
    void listenerRejectsPaymentResultWithMismatchedKey() throws Exception {
        OrderResult order = createTestOrder("USD");
        String message = paymentResultMessage(order, "SUCCEEDED", "PaymentSucceeded");

        assertThrows(
                com.example.order.application.PermanentPaymentResultException.class,
                () -> paymentResultListener.onPaymentResult(
                        new org.apache.kafka.clients.consumer.ConsumerRecord<>(
                                "payment-results", 0, 0, UUID.randomUUID().toString(), message
                        )
                )
        );
        assertEquals(
                "PENDING",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM orders WHERE id = ?",
                        String.class,
                        order.id()
                )
        );
    }

    private OrderResult createTestOrder(String currency) {
        return orderService.createOrder(new CreateOrderCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                currency,
                List.of(new CreateOrderItemCommand(StubProductCatalog.COFFEE_ID, 1))
        ), UUID.randomUUID().toString()).order();
    }

}
