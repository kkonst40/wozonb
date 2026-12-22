package com.example.notification.gateway;

public class TransientNotificationException extends RuntimeException {

    public TransientNotificationException(String message) {
        super(message);
    }

    public TransientNotificationException(String message, Throwable cause) {
        super(message, cause);
    }
}
