package com.example.notification.application;

import com.example.notification.customer.CustomerDirectory;
import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationType;
import com.example.notification.messaging.contract.OrderEvent;
import com.example.notification.messaging.contract.PaymentResultEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

@Component
public class NotificationFactory {

    private final String fromAddress;
    private final CustomerDirectory customerDirectory;

    public NotificationFactory(
            @Value("${app.notification.from-address:no-reply@example.com}") String fromAddress,
            CustomerDirectory customerDirectory
    ) {
        this.fromAddress = fromAddress;
        this.customerDirectory = customerDirectory;
    }

    public NotificationDraft orderCreated(OrderEvent event) {
        UUID orderId = event.payload().id();
        UUID customerId = event.payload().customerId();
        String subject = "Order " + shortId(orderId) + " received";
        String body = """
                Hello,

                We received your order %s for %s %s.
                Payment is being processed. We will send another notification once it is complete.

                This is an automated message from %s.
                """.formatted(
                orderId,
                formatAmount(event.payload().totalAmount()),
                event.payload().currency(),
                fromAddress
        );
        return new NotificationDraft(
                NotificationChannel.EMAIL,
                NotificationType.ORDER_CREATED,
                emailFor(customerId),
                subject,
                body
        );
    }

    public NotificationDraft paymentResult(PaymentResultEvent event, UUID customerId) {
        NotificationType type = switch (event.status()) {
            case "SUCCEEDED" -> NotificationType.PAYMENT_SUCCEEDED;
            case "DECLINED", "FAILED" -> NotificationType.PAYMENT_FAILED;
            case "TIMED_OUT" -> NotificationType.PAYMENT_TIMED_OUT;
            default -> throw new IllegalArgumentException("Unsupported payment status " + event.status());
        };
        if (customerId == null) {
            throw new TransientNotificationRecipientException(
                    "Recipient is not available yet for order " + event.orderId()
            );
        }
        String recipient = emailFor(customerId);
        String subject;
        String body;
        switch (type) {
            case PAYMENT_SUCCEEDED -> {
                subject = "Payment for order " + shortId(event.orderId()) + " received";
                body = """
                        Hello,

                        Your payment of %s %s for order %s was successful.
                        Gateway reference: %s.

                        This is an automated message from %s.
                        """.formatted(
                        formatAmount(event.amount()),
                        event.currency(),
                        event.orderId(),
                        event.gatewayReference() == null ? "n/a" : event.gatewayReference(),
                        fromAddress
                );
            }
            case PAYMENT_TIMED_OUT -> {
                subject = "Payment for order " + shortId(event.orderId()) + " timed out";
                body = """
                        Hello,

                        We could not confirm your payment of %s %s for order %s in time.
                        The order has been cancelled. If a charge appears on your card, our support team will review it and issue a refund.

                        This is an automated message from %s.
                        """.formatted(
                        formatAmount(event.amount()),
                        event.currency(),
                        event.orderId(),
                        fromAddress
                );
            }
            default -> {
                subject = "Payment for order " + shortId(event.orderId()) + " failed";
                body = """
                        Hello,

                        Your payment of %s %s for order %s could not be completed.
                        Reason: %s.

                        This is an automated message from %s.
                        """.formatted(
                        formatAmount(event.amount()),
                        event.currency(),
                        event.orderId(),
                        event.failureReason() == null ? "payment was declined" : event.failureReason(),
                        fromAddress
                );
            }
        }
        return new NotificationDraft(NotificationChannel.EMAIL, type, recipient, subject, body);
    }

    private String emailFor(UUID customerId) {
        return customerDirectory.lookup(customerId).email();
    }

    private String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }

    private String formatAmount(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
