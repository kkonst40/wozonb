package com.example.bff.upstream.dto;

import java.util.List;

public record SellerPageDto(
        List<SellerDto> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
