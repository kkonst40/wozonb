package com.example.order.application;

import java.util.List;

public record SellerOrderPageResult(
        List<SellerOrderSummaryResult> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
