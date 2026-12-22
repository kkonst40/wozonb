package com.example.payment.domain;

public enum PaymentMethodStatus {
    PENDING,
    ACTIVE,
    FAILED,
    EXPIRED,
    REVOKED;

    public boolean isActive() {
        return this == ACTIVE;
    }
}
