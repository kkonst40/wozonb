package com.example.order.application;

import java.util.List;
import java.util.UUID;

public record CreateOrderCommand(
        UUID customerId,
        UUID paymentMethodId,
        String currency,
        List<CreateOrderItemCommand> items
) {
}
