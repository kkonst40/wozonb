package com.example.bff.api.dto;

import java.util.List;

public record CustomerProductPageResponse(
        List<CustomerProductResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
