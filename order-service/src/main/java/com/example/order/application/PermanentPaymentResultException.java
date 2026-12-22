package com.example.order.application;

public class PermanentPaymentResultException extends RuntimeException {

    public PermanentPaymentResultException(String message) {
        super(message);
    }

    public PermanentPaymentResultException(String message, Throwable cause) {
        super(message, cause);
    }
}
