package com.example.order.messaging.contract;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderCreatedEvent(
        UUID eventId,
        String eventType,
        String aggregateType,
        UUID aggregateId,
        Instant createdAt,
        Payload payload
) {

    public static final String EVENT_TYPE = "OrderCreated";
    public static final String AGGREGATE_TYPE = "Order";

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
