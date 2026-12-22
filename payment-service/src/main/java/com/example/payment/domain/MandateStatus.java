package com.example.payment.domain;

public enum MandateStatus {
    PENDING,
    ACTIVE,
    REVOKED,
    EXPIRED;

    public boolean isActive() {
        return this == ACTIVE;
    }
}
