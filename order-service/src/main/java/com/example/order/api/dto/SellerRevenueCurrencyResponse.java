package com.example.order.api.dto;

import java.math.BigDecimal;

public record SellerRevenueCurrencyResponse(
        String currency,
        BigDecimal confirmedRevenue,
        long confirmedOrders,
        BigDecimal pendingAmount,
        long pendingOrders,
        long cancelledOrders
) {
}
