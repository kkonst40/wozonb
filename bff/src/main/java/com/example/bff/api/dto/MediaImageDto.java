package com.example.bff.api.dto;

import java.util.UUID;

public record MediaImageDto(
        UUID id,
        boolean primary,
        int position,
        String originalUrl,
        String largeUrl,
        String mediumUrl,
        String thumbUrl,
        String contentType,
        int width,
        int height
) {
}
