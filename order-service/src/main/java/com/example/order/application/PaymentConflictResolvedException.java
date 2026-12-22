package com.example.order.application;

import java.util.UUID;

public class PaymentConflictResolvedException extends RuntimeException {

    public PaymentConflictResolvedException(UUID conflictId) {
        super("Payment conflict is already resolved: " + conflictId);
    }
}
