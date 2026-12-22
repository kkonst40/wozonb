package com.example.notification.application;

import com.example.notification.domain.NotificationAttempt;
import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationType;
import com.example.notification.gateway.NotificationDeliveryResult;
import com.example.notification.gateway.NotificationGateway;
import com.example.notification.gateway.NotificationMessage;
import com.example.notification.gateway.PermanentNotificationException;
import com.example.notification.gateway.TransientNotificationException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationDispatchWorkerTest {

    private static final UUID NOTIFICATION_ID = UUID.randomUUID();
    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    private final NotificationProcessingService processingService = mock(NotificationProcessingService.class);
    private final NotificationGateway gateway = mock(NotificationGateway.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final NotificationDispatchWorker worker =
            new NotificationDispatchWorker(processingService, gateway, meterRegistry);

    @BeforeEach
    void defaultStubs() {
        when(processingService.renewLease(any())).thenReturn(true);
    }

    @Test
    void dispatchesAcceptedNotificationAndCompletesIt() {
        NotificationAttempt attempt = attempt();
        when(processingService.claimDueNotifications()).thenReturn(List.of(attempt));
        when(gateway.send(any(), eq("notification:" + NOTIFICATION_ID)))
                .thenReturn(NotificationDeliveryResult.ACCEPTED);

        worker.processDueNotifications();

        ArgumentCaptor<NotificationMessage> captor = ArgumentCaptor.forClass(NotificationMessage.class);
        InOrder order = inOrder(processingService, gateway);
        order.verify(processingService).claimDueNotifications();
        order.verify(processingService).renewLease(attempt);
        order.verify(gateway).send(captor.capture(), eq("notification:" + NOTIFICATION_ID));
        order.verify(processingService).complete(attempt, NotificationDeliveryResult.ACCEPTED);
        assertEquals(NOTIFICATION_ID, captor.getValue().notificationId());
        assertEquals(ORDER_ID, captor.getValue().orderId());
        assertEquals(CUSTOMER_ID, captor.getValue().customerId());
        assertEquals(1.0, meterRegistry.find("notifications.gateway.requests")
                .tag("result", "accepted").counter().count());
        assertEquals(1.0, meterRegistry.find("notifications.processing.attempt.duration")
                .tag("outcome", "accepted").timer().count());
    }

    @Test
    void handlesDeliveredNotification() {
        NotificationAttempt attempt = attempt();
        when(processingService.claimDueNotifications()).thenReturn(List.of(attempt));
        when(gateway.send(any(), any())).thenReturn(NotificationDeliveryResult.DELIVERED);

        worker.processDueNotifications();

        verify(processingService).complete(attempt, NotificationDeliveryResult.DELIVERED);
        assertEquals(1.0, meterRegistry.find("notifications.gateway.requests")
                .tag("result", "delivered").counter().count());
    }

    @Test
    void schedulesRetryOnTransientFailure() {
        NotificationAttempt attempt = attempt();
        when(processingService.claimDueNotifications()).thenReturn(List.of(attempt));
        when(gateway.send(any(), any())).thenThrow(new TransientNotificationException("temporary"));
        when(processingService.retry(attempt, "temporary")).thenReturn(false);

        worker.processDueNotifications();

        verify(processingService).retry(attempt, "temporary");
        verify(processingService, never()).fail(any(), any());
        assertEquals(1.0, meterRegistry.find("notifications.gateway.requests")
                .tag("result", "transient_error").counter().count());
        assertEquals(1.0, meterRegistry.find("notifications.processing.attempt.duration")
                .tag("outcome", "retried").timer().count());
    }

    @Test
    void marksNotificationFailedWhenTransientRetriesAreExhausted() {
        NotificationAttempt attempt = attempt();
        when(processingService.claimDueNotifications()).thenReturn(List.of(attempt));
        when(gateway.send(any(), any())).thenThrow(new TransientNotificationException("temporary"));
        when(processingService.retry(attempt, "temporary")).thenReturn(true);

        worker.processDueNotifications();

        verify(processingService).retry(attempt, "temporary");
        verify(processingService, never()).complete(any(), any());
        assertEquals(1.0, meterRegistry.find("notifications.gateway.requests")
                .tag("result", "transient_error").counter().count());
        assertEquals(1.0, meterRegistry.find("notifications.processing.attempt.duration")
                .tag("outcome", "failed").timer().count());
    }

    @Test
    void failsNotificationOnPermanentGatewayError() {
        NotificationAttempt attempt = attempt();
        when(processingService.claimDueNotifications()).thenReturn(List.of(attempt));
        when(gateway.send(any(), any())).thenThrow(new PermanentNotificationException("rejected"));

        worker.processDueNotifications();

        verify(processingService).fail(attempt, "rejected");
        verify(processingService, never()).retry(any(), any());
        assertEquals(1.0, meterRegistry.find("notifications.gateway.requests")
                .tag("result", "permanent_error").counter().count());
        assertEquals(1.0, meterRegistry.find("notifications.processing.attempt.duration")
                .tag("outcome", "failed").timer().count());
    }

    @Test
    void doesNotClassifyUnexpectedGatewayErrorsAndContinuesWithNextAttempt() {
        NotificationAttempt failing = attempt();
        NotificationAttempt succeeding = attempt();
        when(processingService.claimDueNotifications()).thenReturn(List.of(failing, succeeding));
        when(gateway.send(any(), any()))
                .thenThrow(new IllegalStateException("boom"))
                .thenReturn(NotificationDeliveryResult.ACCEPTED);

        worker.processDueNotifications();

        verify(processingService, never()).fail(failing, "boom");
        verify(processingService, never()).retry(failing, "boom");
        verify(processingService).complete(succeeding, NotificationDeliveryResult.ACCEPTED);
    }

    @Test
    void leavesNotificationProcessingWhenCompletionFails() {
        NotificationAttempt attempt = attempt();
        when(processingService.claimDueNotifications()).thenReturn(List.of(attempt));
        when(gateway.send(any(), any())).thenReturn(NotificationDeliveryResult.ACCEPTED);
        org.mockito.Mockito.doThrow(new IllegalStateException("completion failed"))
                .when(processingService).complete(attempt, NotificationDeliveryResult.ACCEPTED);

        worker.processDueNotifications();

        verify(processingService, never()).retry(any(), any());
        verify(processingService, never()).fail(any(), any());
        assertEquals(1.0, meterRegistry.find("notifications.gateway.requests")
                .tag("result", "accepted").counter().count());
    }

    @Test
    void renewsLeaseBeforeSendingAndSkipsAttemptWhenLeaseIsLost() {
        NotificationAttempt first = attempt(UUID.randomUUID());
        NotificationAttempt second = attempt(UUID.randomUUID());
        when(processingService.claimDueNotifications()).thenReturn(List.of(first, second));
        when(processingService.renewLease(first)).thenReturn(false);
        when(processingService.renewLease(second)).thenReturn(true);
        when(gateway.send(any(), any())).thenReturn(NotificationDeliveryResult.ACCEPTED);

        worker.processDueNotifications();

        InOrder order = inOrder(processingService);
        order.verify(processingService).claimDueNotifications();
        order.verify(processingService).renewLease(first);
        order.verify(processingService).renewLease(second);
        verify(processingService, never()).renewRemainingLeases(anyList());
        verify(gateway, never()).send(any(), eq("notification:" + first.notificationId()));
        verify(processingService, never()).complete(eq(first), any());
        verify(gateway).send(any(), eq("notification:" + second.notificationId()));
        verify(processingService).complete(second, NotificationDeliveryResult.ACCEPTED);
        assertEquals(1.0, meterRegistry.find("notifications.processing.attempt.duration")
                .tag("outcome", "lease_lost").timer().count());
    }

    @Test
    void refreshesLeasesOfRemainingClaimedNotificationsInBatch() {
        NotificationAttempt first = attempt(UUID.randomUUID());
        NotificationAttempt second = attempt(UUID.randomUUID());
        when(processingService.claimDueNotifications()).thenReturn(List.of(first, second));
        when(gateway.send(any(), any())).thenReturn(NotificationDeliveryResult.ACCEPTED);

        worker.processDueNotifications();

        verify(processingService).renewLease(first);
        verify(processingService).renewRemainingLeases(List.of(second));
        verify(processingService).renewLease(second);
    }

    private NotificationAttempt attempt() {
        return attempt(NOTIFICATION_ID);
    }

    private NotificationAttempt attempt(UUID notificationId) {
        return new NotificationAttempt(
                notificationId,
                ORDER_ID,
                CUSTOMER_ID,
                NotificationChannel.EMAIL,
                NotificationType.ORDER_CREATED,
                "customer@example.com",
                "Order received",
                "Hello",
                1,
                null
        );
    }
}
