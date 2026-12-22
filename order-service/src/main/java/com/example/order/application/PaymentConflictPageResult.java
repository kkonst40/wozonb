package com.example.order.application;

import java.util.List;

public record PaymentConflictPageResult(
        List<PaymentConflictResult> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
