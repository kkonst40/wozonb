package com.example.order.api.dto;

import java.util.List;

public record PaymentConflictPageResponse(
        List<PaymentConflictResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
