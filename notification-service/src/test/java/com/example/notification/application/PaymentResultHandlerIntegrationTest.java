package com.example.notification.application;

import com.example.notification.TestcontainersConfiguration;
import com.example.notification.messaging.NotificationEventFixtures;
import com.example.notification.messaging.contract.OrderEvent;
import com.example.notification.messaging.contract.PaymentResultEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.outbox.poll-interval=1h"
})
class PaymentResultHandlerIntegrationTest {

    @Autowired
    private OrderCreatedHandler orderCreatedHandler;

    @Autowired
    private PaymentResultHandler paymentResultHandler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void createsNotificationUsingCustomerFromOrderProjection() {
        UUID orderEventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String orderMessage = NotificationEventFixtures.orderCreatedMessage(
                orderEventId,
                orderId,
                customerId
        );
        OrderEvent orderEvent = jsonMapper.readValue(orderMessage, OrderEvent.class);
        orderCreatedHandler.handle(orderEvent, orderMessage);

        UUID paymentEventId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        String paymentMessage = NotificationEventFixtures.paymentSucceededMessage(
                paymentEventId,
                paymentId,
                orderId,
                customerId
        );
        PaymentResultEvent paymentEvent = jsonMapper.readValue(
                paymentMessage,
                PaymentResultEvent.class
        );

        paymentResultHandler.handle(paymentEvent, paymentMessage);
        paymentResultHandler.handle(paymentEvent, paymentMessage);

        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notifications WHERE source_event_id = ?",
                        Integer.class,
                        paymentEventId
                )
        );
        assertEquals(
                "PAYMENT_SUCCEEDED",
                jdbcTemplate.queryForObject(
                        "SELECT type FROM notifications WHERE source_event_id = ?",
                        String.class,
                        paymentEventId
                )
        );
        assertEquals(
                customerId.toString(),
                jdbcTemplate.queryForObject(
                        "SELECT customer_id::text FROM notifications WHERE source_event_id = ?",
                        String.class,
                        paymentEventId
                )
        );
        assertEquals(
                "PENDING",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM notifications WHERE source_event_id = ?",
                        String.class,
                        paymentEventId
                )
        );
    }

    @Test
    void doesNotInventRecipientWhenCustomerAndOrderProjectionAreMissing() {
        UUID paymentEventId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String paymentMessage = NotificationEventFixtures.paymentFailedMessage(
                paymentEventId,
                paymentId,
                orderId
        );
        PaymentResultEvent paymentEvent = jsonMapper.readValue(
                paymentMessage,
                PaymentResultEvent.class
        );

        assertThrows(
                TransientNotificationRecipientException.class,
                () -> paymentResultHandler.handle(paymentEvent, paymentMessage)
        );
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notifications WHERE source_event_id = ?",
                        Integer.class,
                        paymentEventId
                )
        );
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM inbox_events WHERE event_id = ?",
                        Integer.class,
                        paymentEventId
                )
        );
    }

    @Test
    void rejectsEventTypeAndStatusMismatchBeforeWritingToInbox() {
        UUID eventId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = NotificationEventFixtures.paymentResultMessage(
                eventId,
                paymentId,
                orderId,
                "PaymentFailed",
                "SUCCEEDED",
                "ref",
                null
        );
        PaymentResultEvent event = jsonMapper.readValue(message, PaymentResultEvent.class);

        assertThrows(IllegalArgumentException.class, () -> paymentResultHandler.handle(event, message));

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
    void createsPaymentTimedOutNotificationUsingOrderProjection() {
        UUID orderEventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String orderMessage = NotificationEventFixtures.orderCreatedMessage(
                orderEventId,
                orderId,
                customerId
        );
        orderCreatedHandler.handle(
                jsonMapper.readValue(orderMessage, OrderEvent.class),
                orderMessage
        );

        UUID paymentEventId = UUID.randomUUID();
        String paymentMessage = NotificationEventFixtures.paymentResultMessage(
                paymentEventId,
                UUID.randomUUID(),
                orderId,
                "PaymentTimedOut",
                "TIMED_OUT",
                null,
                "Payment gateway outcome remains unknown"
        );
        PaymentResultEvent paymentEvent = jsonMapper.readValue(
                paymentMessage,
                PaymentResultEvent.class
        );

        paymentResultHandler.handle(paymentEvent, paymentMessage);

        assertEquals(
                "PAYMENT_TIMED_OUT",
                jdbcTemplate.queryForObject(
                        "SELECT type FROM notifications WHERE source_event_id = ?",
                        String.class,
                        paymentEventId
                )
        );
    }

    @Test
    void resolvesCustomerFromOrderProjectionWhenEventHasNoCustomer() {
        UUID orderEventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String orderMessage = NotificationEventFixtures.orderCreatedMessage(
                orderEventId,
                orderId,
                customerId
        );
        orderCreatedHandler.handle(
                jsonMapper.readValue(orderMessage, OrderEvent.class),
                orderMessage
        );

        UUID paymentEventId = UUID.randomUUID();
        String paymentMessage = NotificationEventFixtures.paymentFailedMessage(
                paymentEventId,
                UUID.randomUUID(),
                orderId
        );
        PaymentResultEvent paymentEvent = jsonMapper.readValue(
                paymentMessage,
                PaymentResultEvent.class
        );

        paymentResultHandler.handle(paymentEvent, paymentMessage);

        assertEquals(
                customerId.toString(),
                jdbcTemplate.queryForObject(
                        "SELECT customer_id::text FROM notifications WHERE source_event_id = ?",
                        String.class,
                        paymentEventId
                )
        );
        assertEquals(
                "PAYMENT_FAILED",
                jdbcTemplate.queryForObject(
                        "SELECT type FROM notifications WHERE source_event_id = ?",
                        String.class,
                        paymentEventId
                )
        );
    }
}
