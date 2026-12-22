package com.example.bff.upstream.dto;

import java.util.List;

public record NotificationPageDto(
        List<NotificationDto> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
