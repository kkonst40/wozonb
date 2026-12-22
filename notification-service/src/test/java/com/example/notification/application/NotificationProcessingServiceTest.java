package com.example.notification.application;

import com.example.notification.domain.NotificationAttempt;
import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationStatus;
import com.example.notification.domain.NotificationType;
import com.example.notification.domain.RetryPolicy;
import com.example.notification.gateway.NotificationDeliveryResult;
import com.example.notification.messaging.contract.NotificationEvent;
import com.example.notification.outbox.NotificationOutboxRepository;
import com.example.notification.repository.NotificationRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationProcessingServiceTest {

    private static final UUID NOTIFICATION_ID = UUID.randomUUID();
    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final int MAX_ATTEMPTS = 10;
    private static final Duration LEASE = Duration.ofMinutes(2);
    private static final int BATCH = 20;

    private final NotificationRepository notificationRepository = mock(NotificationRepository.class);
    private final NotificationOutboxRepository outboxRepository = mock(NotificationOutboxRepository.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final RetryPolicy retryPolicy = new RetryPolicy(Duration.ofSeconds(1), Duration.ofSeconds(8));
    private final NotificationProcessingService service = service(MAX_ATTEMPTS, LEASE, BATCH);

    @Test
    void rejectsInvalidConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> service(0, LEASE, BATCH));
        assertThrows(IllegalArgumentException.class, () -> service(MAX_ATTEMPTS, Duration.ZERO, BATCH));
        assertThrows(IllegalArgumentException.class, () -> service(MAX_ATTEMPTS, Duration.ofMillis(-1), BATCH));
        assertThrows(IllegalArgumentException.class, () -> service(MAX_ATTEMPTS, LEASE, 0));
        assertThrows(IllegalArgumentException.class, () -> service(MAX_ATTEMPTS, LEASE, -1));
    }

    @Test
    void claimsDueNotificationsAndFailsExpiredProcessingAttempts() {
        NotificationAttempt expired = attempt(
                MAX_ATTEMPTS,
                "Processing lease expired after maximum attempts"
        );
        NotificationAttempt due = attempt(1);
        when(notificationRepository.failExpiredProcessing(MAX_ATTEMPTS, LEASE))
                .thenReturn(List.of(expired));
        when(notificationRepository.claimDueNotifications(MAX_ATTEMPTS, LEASE, BATCH))
                .thenReturn(List.of(due));

        List<NotificationAttempt> claimed = service.claimDueNotifications();

        assertEquals(1, claimed.size());
        assertEquals(due, claimed.getFirst());
        ArgumentCaptor<NotificationEvent> captor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(outboxRepository).enqueue(captor.capture());
        NotificationEvent failedEvent = captor.getValue();
        assertEquals(NotificationEvent.EVENT_TYPE_FAILED, failedEvent.eventType());
        assertEquals(NOTIFICATION_ID, failedEvent.notificationId());
        assertEquals(ORDER_ID, failedEvent.orderId());
        assertEquals(CUSTOMER_ID, failedEvent.customerId());
        assertEquals("FAILED", failedEvent.status());
        assertEquals("Processing lease expired after maximum attempts", failedEvent.failureReason());
        assertEquals(1.0, meterRegistry.find("notifications.processing.lease_expired").counter().count());
        assertEquals(1.0, meterRegistry.find("notifications.processing.completed")
                .tag("status", "FAILED").counter().count());
        assertEquals(1.0, meterRegistry.find("notifications.processing.failed")
                .tag("reason", "lease_expired").counter().count());
        assertEquals(1.0, meterRegistry.find("notifications.processing.claimed").counter().count());
        InOrder order = inOrder(notificationRepository, outboxRepository);
        order.verify(notificationRepository).failExpiredProcessing(MAX_ATTEMPTS, LEASE);
        order.verify(outboxRepository).enqueue(any());
        order.verify(notificationRepository).claimDueNotifications(MAX_ATTEMPTS, LEASE, BATCH);
    }

    @Test
    void marksNotificationAcceptedAndEnqueuesAcceptedEvent() {
        NotificationAttempt attempt = attempt(1);
        when(notificationRepository.markAccepted(NOTIFICATION_ID, 1)).thenReturn(1);

        service.complete(attempt, NotificationDeliveryResult.ACCEPTED);

        ArgumentCaptor<NotificationEvent> captor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(outboxRepository).enqueue(captor.capture());
        assertEquals(NotificationEvent.EVENT_TYPE_ACCEPTED, captor.getValue().eventType());
        assertEquals("ACCEPTED", captor.getValue().status());
        verify(notificationRepository).markAccepted(NOTIFICATION_ID, 1);
        verify(notificationRepository, never()).markSent(any(), anyInt());
    }

    @Test
    void marksNotificationSentOnlyForExplicitDelivery() {
        NotificationAttempt attempt = attempt(1);
        when(notificationRepository.markSent(NOTIFICATION_ID, 1)).thenReturn(1);

        service.complete(attempt, NotificationDeliveryResult.DELIVERED);

        ArgumentCaptor<NotificationEvent> captor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(outboxRepository).enqueue(captor.capture());
        assertEquals(NotificationEvent.EVENT_TYPE_SENT, captor.getValue().eventType());
        assertEquals("SENT", captor.getValue().status());
        verify(notificationRepository).markSent(NOTIFICATION_ID, 1);
    }

    @Test
    void throwsWhenCompletionUpdatesNoNotification() {
        NotificationAttempt attempt = attempt(1);
        when(notificationRepository.markAccepted(NOTIFICATION_ID, 1)).thenReturn(0);

        assertThrows(IllegalStateException.class,
                () -> service.complete(attempt, NotificationDeliveryResult.ACCEPTED));
        verify(outboxRepository, never()).enqueue(any());
    }

    @Test
    void schedulesRetryBelowTheAttemptLimit() {
        NotificationAttempt attempt = attempt(MAX_ATTEMPTS - 1);
        when(notificationRepository.scheduleRetry(
                eq(NOTIFICATION_ID), eq(MAX_ATTEMPTS - 1), eq(NotificationStatus.PENDING),
                any(Instant.class), eq("temporary")))
                .thenReturn(1);

        boolean exhausted = service.retry(attempt, "temporary");

        assertFalse(exhausted);
        verify(outboxRepository, never()).enqueue(any());
        assertEquals(1.0, meterRegistry.find("notifications.retry.scheduled").counter().count());
    }

    @Test
    void failsNotificationWhenRetriesAreExhausted() {
        NotificationAttempt attempt = attempt(MAX_ATTEMPTS);
        when(notificationRepository.scheduleRetry(
                eq(NOTIFICATION_ID), eq(MAX_ATTEMPTS), eq(NotificationStatus.FAILED),
                any(Instant.class), eq("temporary")))
                .thenReturn(1);

        boolean exhausted = service.retry(attempt, "temporary");

        assertTrue(exhausted);
        ArgumentCaptor<NotificationEvent> captor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(outboxRepository).enqueue(captor.capture());
        assertEquals(NotificationEvent.EVENT_TYPE_FAILED, captor.getValue().eventType());
        assertEquals("temporary", captor.getValue().failureReason());
        assertEquals(1.0, meterRegistry.find("notifications.processing.failed")
                .tag("reason", "retries_exhausted").counter().count());
    }

    @Test
    void throwsWhenRetryUpdatesNoNotification() {
        NotificationAttempt attempt = attempt(1);
        when(notificationRepository.scheduleRetry(
                eq(NOTIFICATION_ID), eq(1), eq(NotificationStatus.PENDING),
                any(Instant.class), eq("temporary")))
                .thenReturn(0);

        assertThrows(IllegalStateException.class, () -> service.retry(attempt, "temporary"));
        verify(outboxRepository, never()).enqueue(any());
    }

    @Test
    void failsNotificationPermanently() {
        NotificationAttempt attempt = attempt(1);
        when(notificationRepository.markFailed(NOTIFICATION_ID, 1, "rejected")).thenReturn(1);

        service.fail(attempt, "rejected");

        ArgumentCaptor<NotificationEvent> captor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(outboxRepository).enqueue(captor.capture());
        assertEquals("rejected", captor.getValue().failureReason());
        assertEquals(1.0, meterRegistry.find("notifications.processing.failed")
                .tag("reason", "permanent_error").counter().count());
    }

    @Test
    void throwsWhenPermanentFailureUpdatesNoNotification() {
        NotificationAttempt attempt = attempt(1);
        when(notificationRepository.markFailed(NOTIFICATION_ID, 1, "rejected")).thenReturn(0);

        assertThrows(IllegalStateException.class, () -> service.fail(attempt, "rejected"));
        verify(outboxRepository, never()).enqueue(any());
    }

    @Test
    void renewsLeaseForCurrentAttemptAndReportsLostClaim() {
        NotificationAttempt attempt = attempt(2);
        when(notificationRepository.renewLease(NOTIFICATION_ID, 2)).thenReturn(1, 0);

        assertTrue(service.renewLease(attempt));
        assertFalse(service.renewLease(attempt));
        assertEquals(1.0, meterRegistry.find("notifications.processing.lease_lost").counter().count());
    }

    @Test
    void renewsRemainingLeasesForNonEmptyBatch() {
        NotificationAttempt first = attempt(1);
        NotificationAttempt second = attempt(2);
        List<NotificationAttempt> remaining = List.of(first, second);

        service.renewRemainingLeases(remaining);

        verify(notificationRepository).renewLeases(remaining);
    }

    @Test
    void skipsRenewingRemainingLeasesForEmptyBatch() {
        service.renewRemainingLeases(List.of());

        verify(notificationRepository, never()).renewLeases(anyList());
    }

    @Test
    void recordsCompletedMetricWhenDeliveryIsConfirmed() {
        NotificationAttempt attempt = attempt(3);
        when(notificationRepository.markSent(NOTIFICATION_ID, 3)).thenReturn(1);

        service.complete(attempt, NotificationDeliveryResult.DELIVERED);

        verify(notificationRepository).markSent(NOTIFICATION_ID, 3);
        assertEquals(1.0, meterRegistry.find("notifications.processing.completed")
                .tag("status", "SENT").counter().count());
    }

    private NotificationProcessingService service(int maxAttempts, Duration lease, int batchSize) {
        return new NotificationProcessingService(
                notificationRepository,
                outboxRepository,
                new NotificationEventFactory(),
                retryPolicy,
                meterRegistry,
                maxAttempts,
                lease,
                batchSize
        );
    }

    private NotificationAttempt attempt(int attemptCount) {
        return attempt(attemptCount, null);
    }

    private NotificationAttempt attempt(int attemptCount, String lastError) {
        return new NotificationAttempt(
                NOTIFICATION_ID,
                ORDER_ID,
                CUSTOMER_ID,
                NotificationChannel.EMAIL,
                NotificationType.ORDER_CREATED,
                "customer@example.com",
                "Order received",
                "Hello",
                attemptCount,
                lastError
        );
    }
}
