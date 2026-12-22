package com.example.notification.messaging.contract;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderEvent(
        UUID eventId,
        String eventType,
        String aggregateType,
        UUID aggregateId,
        Instant createdAt,
        Payload payload
) {

    public record Payload(
            UUID id,
            UUID customerId,
            UUID paymentMethodId,
            String status,
            String currency,
            BigDecimal totalAmount,
            Instant createdAt,
            List<Item> items
    ) {
    }

    public record Item(
            int lineNumber,
            UUID productId,
            String productName,
            int quantity,
            BigDecimal unitPrice
    ) {
    }
}
