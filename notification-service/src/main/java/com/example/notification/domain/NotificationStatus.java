package com.example.notification.domain;

public enum NotificationStatus {
    PENDING,
    PROCESSING,
    ACCEPTED,
    SENT,
    FAILED;

    public boolean isTerminal() {
        return this == SENT || this == FAILED;
    }

    public boolean isDispatchComplete() {
        return this == ACCEPTED || isTerminal();
    }
}
