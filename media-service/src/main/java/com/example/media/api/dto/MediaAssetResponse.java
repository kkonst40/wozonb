package com.example.media.api.dto;

import com.example.media.domain.MediaAsset;
import com.example.media.domain.MediaEntityType;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public record MediaAssetResponse(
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
        Map<String, MediaVariantResponse> variants
) {
    public static MediaAssetResponse from(MediaAsset asset) {
        Map<String, MediaVariantResponse> variants = new LinkedHashMap<>();
        for (MediaAsset.StoredVariant variant : asset.variants()) {
            variants.put(variant.variant().name(), new MediaVariantResponse(
                    variant.variant().name(),
                    variant.contentType(),
                    variant.checksum(),
                    variant.sizeBytes(),
                    variant.width(),
                    variant.height()
            ));
        }
        return new MediaAssetResponse(
                asset.id(),
                asset.entityType(),
                asset.entityId(),
                asset.position(),
                asset.primary(),
                asset.contentType(),
                asset.sizeBytes(),
                asset.width(),
                asset.height(),
                asset.checksum(),
                asset.originalFilename(),
                asset.createdAt(),
                variants
        );
    }
}
