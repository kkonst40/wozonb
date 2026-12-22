package com.example.notification.messaging;

import java.time.Instant;
import java.util.UUID;

public final class NotificationEventFixtures {

    private static final UUID DEFAULT_CUSTOMER_ID =
            UUID.fromString("33333333-3333-3333-3333-333333333333");

    private NotificationEventFixtures() {
    }

    public static String orderCreatedMessage(UUID eventId, UUID orderId, UUID customerId) {
        return """
                {
                  "eventId": "%s",
                  "eventType": "OrderCreated",
                  "aggregateType": "Order",
                  "aggregateId": "%s",
                  "createdAt": "%s",
                  "payload": {
                    "id": "%s",
                    "customerId": "%s",
                    "paymentMethodId": "%s",
                    "status": "PENDING",
                    "currency": "USD",
                    "totalAmount": 42.50,
                    "createdAt": "%s",
                    "items": [
                      {
                        "lineNumber": 1,
                        "productId": "%s",
                        "productName": "Coffee",
                        "quantity": 2,
                        "unitPrice": 21.25
                      }
                    ]
                  }
                }
                """.formatted(
                eventId,
                orderId,
                Instant.parse("2026-11-28T12:00:00Z"),
                orderId,
                customerId,
                UUID.randomUUID(),
                Instant.parse("2026-11-28T12:00:00Z"),
                UUID.randomUUID()
        );
    }

    public static String paymentSucceededMessage(UUID eventId, UUID paymentId, UUID orderId) {
        return paymentSucceededMessage(eventId, paymentId, orderId, DEFAULT_CUSTOMER_ID);
    }

    public static String paymentSucceededMessage(
            UUID eventId,
            UUID paymentId,
            UUID orderId,
            UUID customerId
    ) {
        return paymentResultMessage(
                eventId,
                paymentId,
                orderId,
                customerId,
                "PaymentSucceeded",
                "SUCCEEDED",
                "stub-payment:test",
                null
        );
    }

    public static String paymentFailedMessage(UUID eventId, UUID paymentId, UUID orderId) {
        return paymentResultMessage(
                eventId,
                paymentId,
                orderId,
                null,
                "PaymentFailed",
                "DECLINED",
                null,
                "Payment declined by gateway"
        );
    }

    public static String paymentResultMessage(
            UUID eventId,
            UUID paymentId,
            UUID orderId,
            String eventType,
            String status,
            String gatewayReference,
            String failureReason
    ) {
        return paymentResultMessage(
                eventId,
                paymentId,
                orderId,
                null,
                eventType,
                status,
                gatewayReference,
                failureReason
        );
    }

    private static String paymentResultMessage(
            UUID eventId,
            UUID paymentId,
            UUID orderId,
            UUID customerId,
            String eventType,
            String status,
            String gatewayReference,
            String failureReason
    ) {
        return """
                {
                  "eventId": "%s",
                  "eventType": "%s",
                  "paymentId": "%s",
                  "orderId": "%s",
                  "customerId": %s,
                  "status": "%s",
                  "amount": 42.50,
                  "currency": "USD",
                  "gatewayReference": %s,
                  "failureReason": %s,
                  "occurredAt": "%s"
                }
                """.formatted(
                eventId,
                eventType,
                paymentId,
                orderId,
                jsonString(customerId == null ? null : customerId.toString()),
                status,
                jsonString(gatewayReference),
                jsonString(failureReason),
                Instant.parse("2026-11-28T16:55:00Z")
        );
    }

    private static String jsonString(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }
}
