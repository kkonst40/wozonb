package com.example.seller.application;

import java.util.List;

public record SellerPageResult(
        List<SellerResult> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
