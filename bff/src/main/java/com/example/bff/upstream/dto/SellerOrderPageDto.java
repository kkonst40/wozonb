package com.example.bff.upstream.dto;

import java.util.List;

public record SellerOrderPageDto(
        List<SellerOrderSummaryDto> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
