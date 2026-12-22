package com.example.payment.application;

import com.example.payment.domain.PaymentAttempt;
import com.example.payment.domain.PaymentStatus;
import com.example.payment.messaging.contract.PaymentResultEvent;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
public class PaymentResultFactory {

    public PaymentResultEvent createTimedOut(PaymentAttempt attempt, String failureReason) {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                "PaymentTimedOut",
                attempt.paymentId(),
                attempt.orderId(),
                attempt.customerId(),
                "TIMED_OUT",
                attempt.amount(),
                attempt.currency(),
                null,
                failureReason,
                Instant.now()
        );
    }

    public PaymentResultEvent create(
            PaymentAttempt attempt,
            PaymentStatus status,
            String gatewayReference,
            String failureReason
    ) {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                status.isFailure() ? "PaymentFailed" : "PaymentSucceeded",
                attempt.paymentId(),
                attempt.orderId(),
                attempt.customerId(),
                status.name(),
                attempt.amount(),
                attempt.currency(),
                gatewayReference,
                failureReason,
                Instant.now()
        );
    }
}
