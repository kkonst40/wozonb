package com.example.payment.gateway;

public record PaymentLookupResult(Status status, PaymentGatewayResult result) {

    public static PaymentLookupResult notFound() {
        return new PaymentLookupResult(Status.NOT_FOUND, null);
    }

    public static PaymentLookupResult found(PaymentGatewayResult result) {
        return new PaymentLookupResult(Status.FOUND, result);
    }

    public static PaymentLookupResult unknown() {
        return new PaymentLookupResult(Status.UNKNOWN, null);
    }

    public enum Status {
        NOT_FOUND,
        FOUND,
        UNKNOWN
    }
}
