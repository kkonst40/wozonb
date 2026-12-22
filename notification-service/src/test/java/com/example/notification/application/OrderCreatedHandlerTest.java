package com.example.notification.application;

import com.example.notification.customer.TransientCustomerDirectoryException;
import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationType;
import com.example.notification.inbox.InboxRepository;
import com.example.notification.messaging.contract.OrderEvent;
import com.example.notification.repository.NotificationRepository;
import com.example.notification.repository.OrderRecipientRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderCreatedHandlerTest {

    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    private final InboxRepository inboxRepository = mock(InboxRepository.class);
    private final OrderRecipientRepository orderRecipientRepository = mock(OrderRecipientRepository.class);
    private final NotificationRepository notificationRepository = mock(NotificationRepository.class);
    private final NotificationFactory notificationFactory = mock(NotificationFactory.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
    private final OrderCreatedHandler handler = new OrderCreatedHandler(
            inboxRepository,
            orderRecipientRepository,
            notificationRepository,
            notificationFactory,
            meterRegistry,
            transactionTemplate
    );

    @BeforeEach
    void defaultStubs() {
        stubTransactions(transactionTemplate);
        when(notificationFactory.orderCreated(any())).thenReturn(new NotificationDraft(
                NotificationChannel.EMAIL,
                NotificationType.ORDER_CREATED,
                "customer@example.com",
                "subject",
                "body"
        ));
    }

    @Test
    void rejectsNullEvent() {
        assertThrows(IllegalArgumentException.class, () -> handler.handle(null, "{}"));
    }

    @Test
    void rejectsInvalidPayloadFields() {
        assertInvalid(event(null, "PENDING", "USD", "10.00", Instant.now(), List.of()));
        assertInvalid(event(ORDER_ID, "PENDING", "USD", "10.00", Instant.now(), null));
        assertInvalid(event(null, "PENDING", "USD", "10.00", Instant.now(), List.of()));
        assertInvalid(payload(null, CUSTOMER_ID, "PENDING", "USD", "10.00", Instant.now(), List.of()));
        assertInvalid(payload(ORDER_ID, null, "PENDING", "USD", "10.00", Instant.now(), List.of()));
        assertInvalid(payload(ORDER_ID, CUSTOMER_ID, "CONFIRMED", "USD", "10.00", Instant.now(), List.of()));
        assertInvalid(payload(ORDER_ID, CUSTOMER_ID, "PENDING", null, "10.00", Instant.now(), List.of()));
        assertInvalid(payload(ORDER_ID, CUSTOMER_ID, "PENDING", "usd", "10.00", Instant.now(), List.of()));
        assertInvalid(payload(ORDER_ID, CUSTOMER_ID, "PENDING", "USDX", "10.00", Instant.now(), List.of()));
        assertInvalid(payload(ORDER_ID, CUSTOMER_ID, "PENDING", "USD", null, Instant.now(), List.of()));
        assertInvalid(payload(ORDER_ID, CUSTOMER_ID, "PENDING", "USD", "-1.00", Instant.now(), List.of()));
        assertInvalid(payload(ORDER_ID, CUSTOMER_ID, "PENDING", "USD", "10.00", null, List.of()));
        assertInvalid(payload(ORDER_ID, CUSTOMER_ID, "PENDING", "USD", "10.00", Instant.now(), null));
    }

    @Test
    void currentlyAcceptsZeroTotal() {
        OrderEvent event = payload(ORDER_ID, CUSTOMER_ID, "PENDING", "USD", "0.00", Instant.now(), List.of());
        when(inboxRepository.tryInsert(any())).thenReturn(true);

        assertDoesNotThrow(() -> handler.handle(event, "{}"));
    }

    @Test
    void createsNotificationInsideTransaction() {
        OrderEvent event = validEvent();
        when(inboxRepository.tryInsert(any())).thenReturn(true);

        handler.handle(event, "{}");

        verify(orderRecipientRepository).upsert(ORDER_ID, CUSTOMER_ID);
        verify(notificationRepository).create(
                any(),
                eq(ORDER_ID),
                eq(null),
                eq(CUSTOMER_ID),
                eq(event.eventId()),
                anyString(),
                eq(NotificationChannel.EMAIL),
                eq(NotificationType.ORDER_CREATED),
                anyString(),
                anyString(),
                anyString()
        );
        assertEquals(1.0, meterRegistry.find("notifications.created")
                .tag("type", "ORDER_CREATED").counter().count());
    }

    @Test
    void ignoresDuplicateEventWithoutCreatingNotification() {
        OrderEvent event = validEvent();
        when(inboxRepository.tryInsert(any())).thenReturn(false);

        handler.handle(event, "{}");

        verify(notificationFactory, never()).orderCreated(any());
        verify(orderRecipientRepository, never()).upsert(any(), any());
        verify(notificationRepository, never()).create(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        assertEquals(1.0, meterRegistry.find("notifications.inbox.duplicates").counter().count());
    }

    @Test
    void resolvesRecipientAfterInsertingNewEventIntoInbox() {
        OrderEvent event = validEvent();
        when(inboxRepository.tryInsert(any())).thenReturn(true);

        handler.handle(event, "{}");

        InOrder order = org.mockito.Mockito.inOrder(
                inboxRepository,
                notificationFactory,
                orderRecipientRepository,
                notificationRepository
        );
        order.verify(inboxRepository).tryInsert(any());
        order.verify(notificationFactory).orderCreated(event);
        order.verify(orderRecipientRepository).upsert(ORDER_ID, CUSTOMER_ID);
        order.verify(notificationRepository).create(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void lookupFailureAfterInboxInsertDoesNotCreateRecipientOrNotification() {
        OrderEvent event = validEvent();
        when(inboxRepository.tryInsert(any())).thenReturn(true);
        when(notificationFactory.orderCreated(event))
                .thenThrow(new TransientCustomerDirectoryException("customer-service unavailable"));

        assertThrows(
                TransientCustomerDirectoryException.class,
                () -> handler.handle(event, "{}")
        );

        InOrder order = org.mockito.Mockito.inOrder(inboxRepository, notificationFactory);
        order.verify(inboxRepository).tryInsert(any());
        order.verify(notificationFactory).orderCreated(event);
        verify(orderRecipientRepository, never()).upsert(any(), any());
        verify(notificationRepository, never()).create(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        assertNull(meterRegistry.find("notifications.created")
                .tag("type", "ORDER_CREATED").counter());
    }

    private void assertInvalid(OrderEvent event) {
        assertThrows(IllegalArgumentException.class, () -> handler.handle(event, "{}"));
        verify(notificationRepository, never()).create(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    private OrderEvent validEvent() {
        return payload(ORDER_ID, CUSTOMER_ID, "PENDING", "USD", "10.00", Instant.now(), List.of());
    }

    private OrderEvent event(UUID aggregateId, String status, String currency, String total,
                             Instant createdAt, List<OrderEvent.Item> items) {
        return new OrderEvent(
                UUID.randomUUID(),
                "OrderCreated",
                "Order",
                aggregateId,
                Instant.now(),
                new OrderEvent.Payload(
                        aggregateId, CUSTOMER_ID, UUID.randomUUID(), status, currency,
                        new BigDecimal(total), createdAt, items)
        );
    }

    private OrderEvent payload(UUID id, UUID customerId, String status, String currency, String total,
                               Instant createdAt, List<OrderEvent.Item> items) {
        return new OrderEvent(
                UUID.randomUUID(),
                "OrderCreated",
                "Order",
                ORDER_ID,
                Instant.now(),
                new OrderEvent.Payload(
                        id, customerId, UUID.randomUUID(), status, currency,
                        total == null ? null : new BigDecimal(total), createdAt, items)
        );
    }

    private void stubTransactions(TransactionTemplate transactionTemplate) {
        doAnswer(invocation -> {
            Consumer<TransactionStatus> action = invocation.getArgument(0);
            action.accept(null);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
    }
}
