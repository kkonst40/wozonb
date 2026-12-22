package com.example.bff.upstream.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderDto(
        UUID id,
        UUID customerId,
        UUID paymentMethodId,
        String status,
        String currency,
        BigDecimal totalAmount,
        Instant createdAt,
        String cancellationReason,
        List<OrderItemDto> items
) {
}
