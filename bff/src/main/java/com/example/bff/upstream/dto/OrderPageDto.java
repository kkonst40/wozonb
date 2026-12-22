package com.example.bff.upstream.dto;

import java.util.List;

public record OrderPageDto(
        List<OrderSummaryDto> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
