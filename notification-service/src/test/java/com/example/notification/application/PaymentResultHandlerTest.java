package com.example.notification.application;

import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationType;
import com.example.notification.inbox.InboxEvent;
import com.example.notification.inbox.InboxRepository;
import com.example.notification.messaging.contract.PaymentResultEvent;
import com.example.notification.repository.NotificationRepository;
import com.example.notification.repository.OrderRecipientRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentResultHandlerTest {

    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID PAYMENT_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    private final InboxRepository inboxRepository = mock(InboxRepository.class);
    private final OrderRecipientRepository orderRecipientRepository = mock(OrderRecipientRepository.class);
    private final NotificationRepository notificationRepository = mock(NotificationRepository.class);
    private final NotificationFactory notificationFactory = mock(NotificationFactory.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
    private final PaymentResultHandler handler = new PaymentResultHandler(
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
        when(notificationFactory.paymentResult(any(), any())).thenReturn(new NotificationDraft(
                NotificationChannel.EMAIL,
                NotificationType.PAYMENT_SUCCEEDED,
                "customer@example.com",
                "subject",
                "body"
        ));
    }

    @Test
    void rejectsNullEvent() {
        assertThrows(NullPointerException.class, () -> handler.handle(null, "{}"));
    }

    @Test
    void rejectsNullRequiredFields() {
        assertThrows(NullPointerException.class, () -> handler.handle(event(
                "PaymentSucceeded", "SUCCEEDED", null, "USD"), "{}"));
        assertThrows(NullPointerException.class, () -> handler.handle(new PaymentResultEvent(
                UUID.randomUUID(), null, PAYMENT_ID, ORDER_ID, CUSTOMER_ID, "SUCCEEDED",
                new BigDecimal("10.00"), "USD", null, null, Instant.now()), "{}"));
        assertThrows(NullPointerException.class, () -> handler.handle(new PaymentResultEvent(
                UUID.randomUUID(), "PaymentSucceeded", PAYMENT_ID, ORDER_ID, CUSTOMER_ID, null,
                new BigDecimal("10.00"), "USD", null, null, Instant.now()), "{}"));
        assertThrows(NullPointerException.class, () -> handler.handle(new PaymentResultEvent(
                UUID.randomUUID(), "PaymentSucceeded", PAYMENT_ID, ORDER_ID, CUSTOMER_ID, "SUCCEEDED",
                new BigDecimal("10.00"), null, null, null, Instant.now()), "{}"));
    }

    @Test
    void rejectsNegativeAmount() {
        assertThrows(IllegalArgumentException.class, () -> handler.handle(
                event("PaymentSucceeded", "SUCCEEDED", "-1.00", "USD"), "{}"));
    }

    @Test
    void rejectsCurrencyThatIsNotThreeUppercaseLetters() {
        for (String currency : List.of("usd", "US", "USDX", "")) {
            assertThrows(IllegalArgumentException.class, () -> handler.handle(
                    event("PaymentSucceeded", "SUCCEEDED", "10.00", currency), "{}"),
                    "Currency should be rejected: " + currency);
        }
    }

    @Test
    void rejectsEventTypeAndStatusMismatch() {
        String[][] invalidPairs = {
                {"PaymentSucceeded", "FAILED"},
                {"PaymentSucceeded", "DECLINED"},
                {"PaymentFailed", "SUCCEEDED"},
                {"PaymentTimedOut", "FAILED"},
                {"PaymentTimedOut", "DECLINED"},
                {"OtherType", "SUCCEEDED"}
        };
        for (String[] pair : invalidPairs) {
            assertThrows(IllegalArgumentException.class, () -> handler.handle(
                    event(pair[0], pair[1], "10.00", "USD"), "{}"),
                    "Pair should be rejected: " + pair[0] + "/" + pair[1]);
        }
    }

    @Test
    void ignoresDuplicateEvent() {
        PaymentResultEvent event = event("PaymentSucceeded", "SUCCEEDED", "10.00", "USD");
        when(inboxRepository.tryInsert(any())).thenReturn(false);

        handler.handle(event, "{}");

        verify(notificationFactory, never()).paymentResult(any(), any());
        verify(orderRecipientRepository, never()).findCustomerId(any());
        verify(notificationRepository, never()).create(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        assertEquals(1.0, meterRegistry.find("notifications.inbox.duplicates").counter().count());
    }

    @Test
    void createsNotificationAndRecordsPaymentAggregateInInbox() {
        PaymentResultEvent event = event("PaymentSucceeded", "SUCCEEDED", "10.00", "USD");
        when(inboxRepository.tryInsert(any())).thenReturn(true);

        handler.handle(event, "{}");

        ArgumentCaptor<InboxEvent> inboxCaptor = ArgumentCaptor.forClass(InboxEvent.class);
        verify(inboxRepository).tryInsert(inboxCaptor.capture());
        assertEquals("Payment", inboxCaptor.getValue().aggregateType());
        assertEquals(PAYMENT_ID, inboxCaptor.getValue().aggregateId());
        verify(orderRecipientRepository, never()).findCustomerId(any());
        verify(notificationRepository).create(
                any(),
                eq(ORDER_ID),
                eq(PAYMENT_ID),
                eq(CUSTOMER_ID),
                eq(event.eventId()),
                anyString(),
                eq(NotificationChannel.EMAIL),
                eq(NotificationType.PAYMENT_SUCCEEDED),
                anyString(),
                anyString(),
                anyString()
        );
        assertEquals(1.0, meterRegistry.find("notifications.created")
                .tag("type", "PAYMENT_SUCCEEDED").counter().count());
        assertEquals(1.0, meterRegistry.find("notifications.creation.duration")
                .tag("type", "PAYMENT_SUCCEEDED").timer().count());
    }

    @Test
    void mapsFailedPaymentResultToPaymentFailedNotificationAndMetrics() {
        PaymentResultEvent event = event("PaymentFailed", "FAILED", "10.00", "USD");
        when(inboxRepository.tryInsert(any())).thenReturn(true);
        when(notificationFactory.paymentResult(event, CUSTOMER_ID)).thenReturn(new NotificationDraft(
                NotificationChannel.EMAIL,
                NotificationType.PAYMENT_FAILED,
                "customer@example.com",
                "Payment failed",
                "body"
        ));

        handler.handle(event, "{}");

        verify(notificationRepository).create(
                any(),
                eq(ORDER_ID),
                eq(PAYMENT_ID),
                eq(CUSTOMER_ID),
                eq(event.eventId()),
                anyString(),
                eq(NotificationChannel.EMAIL),
                eq(NotificationType.PAYMENT_FAILED),
                anyString(),
                anyString(),
                anyString()
        );
        assertEquals(1.0, meterRegistry.find("notifications.created")
                .tag("type", "PAYMENT_FAILED").counter().count());
        assertEquals(1.0, meterRegistry.find("notifications.creation.duration")
                .tag("type", "PAYMENT_FAILED").timer().count());
    }

    @Test
    void mapsTimedOutPaymentResultToPaymentTimedOutNotificationAndMetrics() {
        PaymentResultEvent event = event("PaymentTimedOut", "TIMED_OUT", "10.00", "USD");
        when(inboxRepository.tryInsert(any())).thenReturn(true);
        when(notificationFactory.paymentResult(event, CUSTOMER_ID)).thenReturn(new NotificationDraft(
                NotificationChannel.EMAIL,
                NotificationType.PAYMENT_TIMED_OUT,
                "customer@example.com",
                "Payment timed out",
                "body"
        ));

        handler.handle(event, "{}");

        verify(notificationRepository).create(
                any(),
                eq(ORDER_ID),
                eq(PAYMENT_ID),
                eq(CUSTOMER_ID),
                eq(event.eventId()),
                anyString(),
                eq(NotificationChannel.EMAIL),
                eq(NotificationType.PAYMENT_TIMED_OUT),
                anyString(),
                anyString(),
                anyString()
        );
        assertEquals(1.0, meterRegistry.find("notifications.created")
                .tag("type", "PAYMENT_TIMED_OUT").counter().count());
        assertEquals(1.0, meterRegistry.find("notifications.creation.duration")
                .tag("type", "PAYMENT_TIMED_OUT").timer().count());
    }

    @Test
    void fallsBackToOrderProjectionWhenEventHasNoCustomer() {
        PaymentResultEvent event = new PaymentResultEvent(
                UUID.randomUUID(), "PaymentFailed", PAYMENT_ID, ORDER_ID, null, "FAILED",
                new BigDecimal("10.00"), "USD", null, "declined", Instant.now());
        when(orderRecipientRepository.findCustomerId(ORDER_ID)).thenReturn(Optional.of(CUSTOMER_ID));
        when(inboxRepository.tryInsert(any())).thenReturn(true);

        handler.handle(event, "{}");

        verify(notificationFactory).paymentResult(event, CUSTOMER_ID);
        verify(orderRecipientRepository).findCustomerId(ORDER_ID);
    }

    @Test
    void propagatesTransientRecipientFailureAfterInboxInsertInsideTransaction() {
        PaymentResultEvent event = new PaymentResultEvent(
                UUID.randomUUID(), "PaymentFailed", PAYMENT_ID, ORDER_ID, null, "FAILED",
                new BigDecimal("10.00"), "USD", null, "declined", Instant.now());
        when(inboxRepository.tryInsert(any())).thenReturn(true);
        when(orderRecipientRepository.findCustomerId(ORDER_ID)).thenReturn(Optional.empty());
        when(notificationFactory.paymentResult(event, null))
                .thenThrow(new TransientNotificationRecipientException("no recipient"));

        assertThrows(TransientNotificationRecipientException.class, () -> handler.handle(event, "{}"));
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(inboxRepository, notificationFactory);
        order.verify(inboxRepository).tryInsert(any());
        order.verify(notificationFactory).paymentResult(event, null);
        verify(notificationRepository, never()).create(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    private PaymentResultEvent event(String eventType, String status, String amount, String currency) {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                eventType,
                PAYMENT_ID,
                ORDER_ID,
                CUSTOMER_ID,
                status,
                amount == null ? null : new BigDecimal(amount),
                currency,
                "gateway-1",
                null,
                Instant.now()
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
