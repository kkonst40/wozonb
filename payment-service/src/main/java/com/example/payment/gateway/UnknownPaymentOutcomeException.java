package com.example.payment.gateway;

public class UnknownPaymentOutcomeException extends RuntimeException {

    public UnknownPaymentOutcomeException(String message) {
        super(message);
    }

    public UnknownPaymentOutcomeException(String message, Throwable cause) {
        super(message, cause);
    }
}
