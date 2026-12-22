package com.example.payment.messaging;

import java.time.Instant;
import java.util.UUID;

public final class OrderEventFixtures {

    private OrderEventFixtures() {
    }

    public static String orderCreatedMessage(UUID eventId, UUID orderId) {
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
                UUID.randomUUID(),
                UUID.randomUUID(),
                Instant.parse("2026-11-28T12:00:00Z"),
                UUID.randomUUID()
        );
    }
}
