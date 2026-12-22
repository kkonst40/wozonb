package com.example.notification.application;

import com.example.notification.domain.Notification;
import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationStatus;
import com.example.notification.domain.NotificationType;
import com.example.notification.repository.NotificationRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationQueryServiceTest {

    private final NotificationRepository notificationRepository = mock(NotificationRepository.class);
    private final NotificationQueryService service = new NotificationQueryService(notificationRepository);

    @Test
    void findsNotificationById() {
        UUID id = UUID.randomUUID();
        Notification notification = notification(id);
        when(notificationRepository.findById(id)).thenReturn(Optional.of(notification));

        assertEquals(id, service.findById(id).id());
    }

    @Test
    void throwsWhenNotificationIsMissing() {
        UUID id = UUID.randomUUID();
        when(notificationRepository.findById(id)).thenReturn(Optional.empty());

        assertThrows(NotificationNotFoundException.class, () -> service.findById(id));
    }

    @Test
    void listsNotificationsWithFiltersAndPagination() {
        UUID customerId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Notification notification = notification(UUID.randomUUID());
        when(notificationRepository.count(
                customerId,
                orderId,
                NotificationType.ORDER_CREATED,
                NotificationStatus.PENDING,
                true
        )).thenReturn(3L);
        when(notificationRepository.findPage(
                customerId,
                orderId,
                NotificationType.ORDER_CREATED,
                NotificationStatus.PENDING,
                true,
                2,
                2L
        )).thenReturn(List.of(notification));

        NotificationPage page = service.list(
                customerId,
                orderId,
                NotificationType.ORDER_CREATED,
                NotificationStatus.PENDING,
                true,
                1,
                2
        );

        assertEquals(1, page.items().size());
        assertEquals(1, page.page());
        assertEquals(2, page.size());
        assertEquals(3, page.totalElements());
        assertEquals(2, page.totalPages());
    }

    @Test
    void emptyPageSkipsRepositoryQuery() {
        when(notificationRepository.count(null, null, null, null, null)).thenReturn(0L);

        NotificationPage page = service.list(null, null, null, null, null, 0, 20);

        assertEquals(0, page.items().size());
        assertEquals(0, page.totalElements());
        assertEquals(0, page.totalPages());
        verify(notificationRepository, never()).findPage(
                null, null, null, null, null, 20, 0L
        );
    }

    @Test
    void marksSingleNotificationReadForOwner() {
        UUID id = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        Notification read = notification(id, Instant.parse("2026-12-10T10:00:00Z"));
        when(notificationRepository.markRead(id, customerId)).thenReturn(1);
        when(notificationRepository.findById(id)).thenReturn(Optional.of(read));

        assertEquals(read.readAt(), service.markRead(id, customerId).readAt());
    }

    @Test
    void rejectsMarkingForeignOrMissingNotification() {
        UUID id = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        when(notificationRepository.markRead(id, customerId)).thenReturn(0);

        assertThrows(NotificationNotFoundException.class, () -> service.markRead(id, customerId));
    }

    @Test
    void marksAllNotificationsRead() {
        UUID customerId = UUID.randomUUID();
        when(notificationRepository.markAllRead(customerId)).thenReturn(4);

        assertEquals(4, service.markAllRead(customerId));
    }

    private Notification notification(UUID id) {
        return notification(id, null);
    }

    private Notification notification(UUID id, Instant readAt) {
        return new Notification(
                id,
                UUID.randomUUID(),
                null,
                UUID.randomUUID(),
                NotificationChannel.EMAIL,
                NotificationType.ORDER_CREATED,
                "customer@example.com",
                "subject",
                "body",
                NotificationStatus.PENDING,
                0,
                null,
                Instant.now(),
                null,
                null,
                readAt
        );
    }
}
