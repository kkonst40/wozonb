package com.example.bff.api.dto;

import java.util.List;

public record CustomerNotificationPageResponse(
        List<CustomerNotificationResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
