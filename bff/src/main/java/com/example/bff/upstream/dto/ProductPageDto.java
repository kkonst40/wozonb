package com.example.bff.upstream.dto;

import java.util.List;

public record ProductPageDto(
        List<ProductDto> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
