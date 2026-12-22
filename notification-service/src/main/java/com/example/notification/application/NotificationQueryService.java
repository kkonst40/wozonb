package com.example.notification.application;

import com.example.notification.domain.Notification;
import com.example.notification.domain.NotificationStatus;
import com.example.notification.domain.NotificationType;
import com.example.notification.repository.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class NotificationQueryService {

    private final NotificationRepository notificationRepository;

    public NotificationQueryService(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    @Transactional(readOnly = true)
    public Notification findById(UUID notificationId) {
        return notificationRepository.findById(notificationId)
                .orElseThrow(() -> new NotificationNotFoundException(notificationId));
    }

    @Transactional(readOnly = true)
    public NotificationPage list(
            UUID customerId,
            UUID orderId,
            NotificationType type,
            NotificationStatus status,
            Boolean unread,
            int page,
            int size
    ) {
        long total = notificationRepository.count(customerId, orderId, type, status, unread);
        List<Notification> items = total == 0
                ? List.of()
                : notificationRepository.findPage(
                        customerId,
                        orderId,
                        type,
                        status,
                        unread,
                        size,
                        (long) page * size
                );
        int totalPages = total == 0 ? 0 : (int) ((total + size - 1) / size);
        return new NotificationPage(items, page, size, total, totalPages);
    }

    @Transactional
    public Notification markRead(UUID notificationId, UUID customerId) {
        if (notificationRepository.markRead(notificationId, customerId) == 0) {
            throw new NotificationNotFoundException(notificationId);
        }
        return findById(notificationId);
    }

    @Transactional
    public long markAllRead(UUID customerId) {
        return notificationRepository.markAllRead(customerId);
    }
}
