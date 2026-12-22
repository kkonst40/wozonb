package com.example.order.application;

import java.util.List;

public record OrderPageResult(
        List<OrderSummaryResult> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
