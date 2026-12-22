package com.example.notification.application;

import com.example.notification.TestcontainersConfiguration;
import com.example.notification.customer.CustomerContact;
import com.example.notification.customer.CustomerDirectory;
import com.example.notification.customer.PermanentCustomerDirectoryException;
import com.example.notification.customer.TransientCustomerDirectoryException;
import com.example.notification.messaging.NotificationEventFixtures;
import com.example.notification.messaging.contract.OrderEvent;
import com.example.notification.messaging.contract.PaymentResultEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.outbox.poll-interval=1h"
})
class NotificationInboxIntakeIntegrationTest {

    @Autowired
    private OrderCreatedHandler orderCreatedHandler;

    @Autowired
    private PaymentResultHandler paymentResultHandler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @MockitoBean(name = "customerDirectory")
    private CustomerDirectory customerDirectory;

    @Test
    void duplicateOrderEventDoesNotCallCustomerLookup() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(eventId, orderId, customerId);
        OrderEvent event = jsonMapper.readValue(message, OrderEvent.class);
        when(customerDirectory.lookup(customerId))
                .thenReturn(new CustomerContact(customerId, "customer@example.com"))
                .thenThrow(new PermanentCustomerDirectoryException("duplicate lookup is forbidden"));

        orderCreatedHandler.handle(event, message);

        assertDoesNotThrow(() -> orderCreatedHandler.handle(event, message));
        verify(customerDirectory, times(1)).lookup(customerId);
        assertEquals(1, count("inbox_events", "event_id", eventId));
        assertEquals(1, count("notifications", "source_event_id", eventId));
    }

    @Test
    void duplicatePaymentEventDoesNotCallCustomerLookup() {
        UUID eventId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String message = NotificationEventFixtures.paymentSucceededMessage(
                eventId,
                paymentId,
                orderId,
                customerId
        );
        PaymentResultEvent event = jsonMapper.readValue(message, PaymentResultEvent.class);
        when(customerDirectory.lookup(customerId))
                .thenReturn(new CustomerContact(customerId, "customer@example.com"))
                .thenThrow(new PermanentCustomerDirectoryException("duplicate lookup is forbidden"));

        paymentResultHandler.handle(event, message);

        assertDoesNotThrow(() -> paymentResultHandler.handle(event, message));
        verify(customerDirectory, times(1)).lookup(customerId);
        assertEquals(1, count("inbox_events", "event_id", eventId));
        assertEquals(1, count("notifications", "source_event_id", eventId));
    }

    @Test
    void transientOrderLookupFailureRollsBackInboxAndRetrySucceeds() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(eventId, orderId, customerId);
        OrderEvent event = jsonMapper.readValue(message, OrderEvent.class);
        when(customerDirectory.lookup(customerId))
                .thenThrow(new TransientCustomerDirectoryException("customer-service unavailable"))
                .thenReturn(new CustomerContact(customerId, "customer@example.com"));

        assertThrows(
                TransientCustomerDirectoryException.class,
                () -> orderCreatedHandler.handle(event, message)
        );
        assertEquals(0, count("inbox_events", "event_id", eventId));
        assertEquals(0, count("notifications", "source_event_id", eventId));
        assertEquals(0, count("order_recipients", "order_id", orderId));

        orderCreatedHandler.handle(event, message);

        assertEquals(1, count("inbox_events", "event_id", eventId));
        assertEquals(1, count("notifications", "source_event_id", eventId));
        assertEquals(1, count("order_recipients", "order_id", orderId));
        assertEquals(
                "customer@example.com",
                jdbcTemplate.queryForObject(
                        "SELECT recipient FROM notifications WHERE source_event_id = ?",
                        String.class,
                        eventId
                )
        );
    }

    @Test
    void transientPaymentLookupFailureRollsBackInboxAndRetrySucceeds() {
        UUID eventId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String message = NotificationEventFixtures.paymentSucceededMessage(
                eventId,
                paymentId,
                orderId,
                customerId
        );
        PaymentResultEvent event = jsonMapper.readValue(message, PaymentResultEvent.class);
        when(customerDirectory.lookup(customerId))
                .thenThrow(new TransientCustomerDirectoryException("customer-service unavailable"))
                .thenReturn(new CustomerContact(customerId, "customer@example.com"));

        assertThrows(
                TransientCustomerDirectoryException.class,
                () -> paymentResultHandler.handle(event, message)
        );
        assertEquals(0, count("inbox_events", "event_id", eventId));
        assertEquals(0, count("notifications", "source_event_id", eventId));

        paymentResultHandler.handle(event, message);

        assertEquals(1, count("inbox_events", "event_id", eventId));
        assertEquals(1, count("notifications", "source_event_id", eventId));
    }

    @Test
    void permanentLookupFailureRollsBackInboxBeforeDltHandling() {
        UUID eventId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String message = NotificationEventFixtures.paymentSucceededMessage(
                eventId,
                paymentId,
                orderId,
                customerId
        );
        PaymentResultEvent event = jsonMapper.readValue(message, PaymentResultEvent.class);
        when(customerDirectory.lookup(customerId))
                .thenThrow(new PermanentCustomerDirectoryException("Customer not found"));

        assertThrows(
                PermanentCustomerDirectoryException.class,
                () -> paymentResultHandler.handle(event, message)
        );
        assertEquals(0, count("inbox_events", "event_id", eventId));
        assertEquals(0, count("notifications", "source_event_id", eventId));
    }

    private int count(String table, String column, UUID value) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?",
                Integer.class,
                value
        );
        return count == null ? 0 : count;
    }
}
