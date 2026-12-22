package com.example.product.application;

import java.util.List;

public record ProductPageResult(
        List<ProductResult> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
