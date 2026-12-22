package com.example.media.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record MediaAsset(
        UUID id,
        MediaEntityType entityType,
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
        List<StoredVariant> variants
) {
    public record StoredVariant(
            MediaVariant variant,
            String objectKey,
            String contentType,
            String checksum,
            long sizeBytes,
            int width,
            int height
    ) {
    }
}
