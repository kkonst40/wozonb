package com.example.seller.api.dto;

import java.util.List;

public record SellerPageResponse(
        List<SellerResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
