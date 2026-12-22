package com.example.payment.gateway;

public class PermanentPaymentGatewayException extends RuntimeException {

    public PermanentPaymentGatewayException(String message) {
        super(message);
    }

    public PermanentPaymentGatewayException(String message, Throwable cause) {
        super(message, cause);
    }
}
