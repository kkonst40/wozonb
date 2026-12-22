package com.example.customer.application;

import java.util.List;

public record CustomerPageResult(
        List<CustomerResult> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
