package com.example.media.api.dto;

public record MediaVariantResponse(
        String key,
        String contentType,
        String checksum,
        long sizeBytes,
        int width,
        int height
) {
}
