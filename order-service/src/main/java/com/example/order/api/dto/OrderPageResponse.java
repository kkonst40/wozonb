package com.example.order.api.dto;

import java.util.List;

public record OrderPageResponse(
        List<OrderSummaryResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
