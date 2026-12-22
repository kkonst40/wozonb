package com.example.bff.upstream.dto;

import java.util.List;

public record PaymentPageDto(
        List<PaymentDto> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
