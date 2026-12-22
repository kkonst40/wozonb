package com.example.payment.gateway;

public record CardDetails(
        String brand,
        String last4,
        int expMonth,
        int expYear,
        String billingCountry,
        String fingerprint
) {
}
