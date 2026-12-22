package com.example.payment.application;

import com.example.payment.TestcontainersConfiguration;
import com.example.payment.messaging.OrderEventFixtures;
import com.example.payment.messaging.contract.OrderEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest
class OrderCreatedHandlerIntegrationTest {

    @Autowired
    private OrderCreatedHandler orderCreatedHandler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void processesOrderCreatedEventExactlyOnce() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = OrderEventFixtures.orderCreatedMessage(eventId, orderId);
        OrderEvent event = jsonMapper.readValue(message, OrderEvent.class);

        orderCreatedHandler.handle(event, message);
        orderCreatedHandler.handle(event, message);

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
        assertEquals(
                0,
                new BigDecimal("42.50").compareTo(jdbcTemplate.queryForObject(
                        "SELECT amount FROM payments WHERE order_id = ?",
                        BigDecimal.class,
                        orderId
                ))
        );
    }

    @Test
    void rollsBackInboxRecordWhenPaymentCannotBeCreated() {
        UUID orderId = UUID.randomUUID();
        UUID firstEventId = UUID.randomUUID();
        String firstMessage = OrderEventFixtures.orderCreatedMessage(firstEventId, orderId);
        orderCreatedHandler.handle(jsonMapper.readValue(firstMessage, OrderEvent.class), firstMessage);

        UUID duplicateOrderEventId = UUID.randomUUID();
        String duplicateMessage = OrderEventFixtures.orderCreatedMessage(duplicateOrderEventId, orderId);

        assertThrows(
                RuntimeException.class,
                () -> orderCreatedHandler.handle(
                        jsonMapper.readValue(duplicateMessage, OrderEvent.class),
                        duplicateMessage
                )
        );
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM inbox_events WHERE event_id = ?",
                        Integer.class,
                        duplicateOrderEventId
                )
        );
    }

    @Test
    void rejectsInvalidPayloadBeforeWritingToInbox() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = OrderEventFixtures.orderCreatedMessage(eventId, orderId)
                .replace("\"currency\": \"USD\"", "\"currency\": \"usd\"");
        OrderEvent event = jsonMapper.readValue(message, OrderEvent.class);

        assertThrows(IllegalArgumentException.class, () -> orderCreatedHandler.handle(event, message));

        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM inbox_events WHERE event_id = ?",
                        Integer.class,
                        eventId
                )
        );
    }

    @Test
    void rejectsZeroAmountBeforeWritingToInbox() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = OrderEventFixtures.orderCreatedMessage(eventId, orderId)
                .replace("\"totalAmount\": 42.50", "\"totalAmount\": 0.00");
        OrderEvent event = jsonMapper.readValue(message, OrderEvent.class);

        assertThrows(IllegalArgumentException.class, () -> orderCreatedHandler.handle(event, message));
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
