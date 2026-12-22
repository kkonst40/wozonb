package com.example.payment.gateway;

public class TransientPaymentGatewayException extends RuntimeException {

    public TransientPaymentGatewayException(String message) {
        super(message);
    }

    public TransientPaymentGatewayException(String message, Throwable cause) {
        super(message, cause);
    }
}
