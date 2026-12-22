package com.example.bff.upstream.dto;

import java.util.List;

public record PaymentConflictPageDto(
        List<PaymentConflictDto> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
