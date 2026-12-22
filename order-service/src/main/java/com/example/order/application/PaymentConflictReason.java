package com.example.order.application;

public enum PaymentConflictReason {
    SUCCEEDED_AFTER_CANCELLED,
    FAILED_AFTER_CONFIRMED,
    OTHER_TERMINAL_CONFLICT
}
