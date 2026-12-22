package com.example.notification.customer;

public class PermanentCustomerDirectoryException extends RuntimeException {

    public PermanentCustomerDirectoryException(String message) {
        super(message);
    }

    public PermanentCustomerDirectoryException(String message, Throwable cause) {
        super(message, cause);
    }
}
