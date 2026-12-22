package com.example.bff.upstream.dto;

import java.util.List;

public record CustomerPageDto(
        List<CustomerDto> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
