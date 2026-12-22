package com.example.bff.upstream.dto;

import java.math.BigDecimal;

public record SellerRevenueCurrencyDto(
        String currency,
        BigDecimal confirmedRevenue,
        long confirmedOrders,
        BigDecimal pendingAmount,
        long pendingOrders,
        long cancelledOrders
) {
}
