package com.example.order.api.dto;

import java.util.List;

public record SellerOrderPageResponse(
        List<SellerOrderSummaryResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
