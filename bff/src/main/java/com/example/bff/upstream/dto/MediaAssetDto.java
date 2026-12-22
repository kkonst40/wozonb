package com.example.bff.upstream.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record MediaAssetDto(
        UUID id,
        String entityType,
        UUID entityId,
        int position,
        boolean primary,
        String contentType,
        long sizeBytes,
        int width,
        int height,
        String checksum,
        String originalFilename,
        Instant createdAt,
        Map<String, MediaVariantDto> variants
) {
}
