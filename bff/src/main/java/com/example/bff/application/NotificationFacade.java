package com.example.bff.application;

import com.example.bff.api.dto.CustomerNotificationPageResponse;
import com.example.bff.api.dto.CustomerNotificationResponse;
import com.example.bff.upstream.NotificationClient;
import com.example.bff.upstream.UpstreamHttpException;
import com.example.bff.upstream.dto.NotificationDto;
import com.example.bff.upstream.dto.NotificationPageDto;
import com.example.bff.upstream.dto.ReadAllResponseDto;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class NotificationFacade {

    private final NotificationClient notificationClient;

    public NotificationFacade(NotificationClient notificationClient) {
        this.notificationClient = notificationClient;
    }

    public CustomerNotificationPageResponse listForCustomer(
            UUID customerId,
            UUID orderId,
            String type,
            String status,
            Boolean unread,
            int page,
            int size
    ) {
        return CustomerViewMapper.notificationPage(notificationClient.list(
                customerId,
                orderId,
                type,
                status,
                unread,
                page,
                size
        ));
    }

    public NotificationPageDto listForAdmin(
            UUID customerId,
            UUID orderId,
            String type,
            String status,
            Boolean unread,
            int page,
            int size
    ) {
        return notificationClient.list(customerId, orderId, type, status, unread, page, size);
    }

    public CustomerNotificationResponse getForCustomer(UUID customerId, UUID notificationId) {
        return CustomerViewMapper.notification(ownedNotification(customerId, notificationId));
    }

    public NotificationDto getForAdmin(UUID notificationId) {
        return fetch(notificationId);
    }

    public CustomerNotificationResponse markReadForCustomer(UUID customerId, UUID notificationId) {
        ownedNotification(customerId, notificationId);
        try {
            return CustomerViewMapper.notification(
                    notificationClient.markRead(notificationId, customerId)
            );
        } catch (UpstreamHttpException exception) {
            if (exception.status() == 404) {
                throw new BffNotFoundException(
                        "notification_not_found",
                        "Notification not found: " + notificationId
                );
            }
            throw exception;
        }
    }

    public ReadAllResponseDto markAllReadForCustomer(UUID customerId) {
        return notificationClient.markAllRead(customerId);
    }

    private NotificationDto ownedNotification(UUID customerId, UUID notificationId) {
        NotificationDto notification = fetch(notificationId);
        if (!customerId.equals(notification.customerId())) {
            throw new BffNotFoundException(
                    "notification_not_found",
                    "Notification not found: " + notificationId
            );
        }
        return notification;
    }

    private NotificationDto fetch(UUID notificationId) {
        try {
            return notificationClient.get(notificationId);
        } catch (UpstreamHttpException exception) {
            if (exception.status() == 404) {
                throw new BffNotFoundException(
                        "notification_not_found",
                        "Notification not found: " + notificationId
                );
            }
            throw exception;
        }
    }
}
