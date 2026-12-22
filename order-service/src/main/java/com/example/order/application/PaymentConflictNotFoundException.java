package com.example.order.application;

import java.util.UUID;

public class PaymentConflictNotFoundException extends RuntimeException {

    public PaymentConflictNotFoundException(UUID conflictId) {
        super("Payment conflict not found: " + conflictId);
    }
}
