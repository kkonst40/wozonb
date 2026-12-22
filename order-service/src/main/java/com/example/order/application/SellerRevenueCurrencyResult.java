package com.example.order.application;

import java.math.BigDecimal;

public record SellerRevenueCurrencyResult(
        String currency,
        BigDecimal confirmedRevenue,
        long confirmedOrders,
        BigDecimal pendingAmount,
        long pendingOrders,
        long cancelledOrders
) {
}
