package com.example.notification.customer;

public class TransientCustomerDirectoryException extends RuntimeException {

    public TransientCustomerDirectoryException(String message) {
        super(message);
    }

    public TransientCustomerDirectoryException(String message, Throwable cause) {
        super(message, cause);
    }
}
