package com.example.payment.domain;

public enum PaymentStatus {
    PENDING,
    PROCESSING,
    RECONCILIATION_REQUIRED,
    RECONCILING,
    MANUAL_RECONCILIATION_REQUIRED,
    SUCCEEDED,
    DECLINED,
    FAILED;

    public boolean isFailure() {
        return this == DECLINED || this == FAILED;
    }
}
