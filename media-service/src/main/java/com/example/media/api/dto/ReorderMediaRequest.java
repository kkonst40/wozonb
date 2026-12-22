package com.example.media.api.dto;

import com.example.media.domain.MediaEntityType;

import java.util.List;
import java.util.UUID;

public record ReorderMediaRequest(
        MediaEntityType entityType,
        UUID entityId,
        List<UUID> mediaIds
) {
}
