package com.example.notification.application;

import com.example.notification.domain.Notification;

import java.util.List;

public record NotificationPage(
        List<Notification> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
