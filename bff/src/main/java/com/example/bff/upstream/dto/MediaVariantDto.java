package com.example.bff.upstream.dto;

public record MediaVariantDto(
        String key,
        String contentType,
        String checksum,
        long sizeBytes,
        int width,
        int height
) {
}
