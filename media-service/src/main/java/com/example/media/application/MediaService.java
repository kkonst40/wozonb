package com.example.media.application;

import com.example.media.config.MediaProperties;
import com.example.media.domain.MediaAsset;
import com.example.media.domain.MediaEntityType;
import com.example.media.domain.MediaVariant;
import com.example.media.repository.MediaRepository;
import com.example.media.storage.MediaStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class MediaService {

    private static final Logger logger = LoggerFactory.getLogger(MediaService.class);

    private final MediaRepository repository;
    private final MediaStorage storage;
    private final ImageProcessor imageProcessor;
    private final MediaProperties properties;
    private final MediaMetrics metrics;

    public MediaService(
            MediaRepository repository,
            MediaStorage storage,
            ImageProcessor imageProcessor,
            MediaProperties properties,
            MediaMetrics metrics
    ) {
        this.repository = repository;
        this.storage = storage;
        this.imageProcessor = imageProcessor;
        this.properties = properties;
        this.metrics = metrics;
    }

    @Transactional
    public MediaAsset upload(
            MediaEntityType entityType,
            UUID entityId,
            String originalFilename,
            byte[] content
    ) {
        requireEntity(entityType, entityId);
        if (content == null || content.length == 0) {
            throw new MediaErrors.InvalidImage("Image file is empty");
        }
        if (content.length > properties.maxFileBytes()) {
            throw new MediaErrors.TooLarge(
                    "Image must not exceed " + properties.maxFileBytes() + " bytes"
            );
        }

        ImageProcessor.ProcessedImage processed = imageProcessor.process(content);
        repository.lockEntity(entityType, entityId);
        List<MediaAsset> existing = repository.findActiveByEntity(entityType, entityId);
        UUID assetId = UUID.randomUUID();
        Instant now = Instant.now();
        int position;
        boolean primary;
        List<String> oldKeys = new ArrayList<>();

        if (entityType.singleImage()) {
            position = 0;
            primary = true;
            for (MediaAsset asset : existing) {
                oldKeys.addAll(variantKeys(asset));
                repository.markDeleted(asset.id(), now);
            }
        } else {
            int limit = entityType == MediaEntityType.PRODUCT
                    ? properties.maxProductImages()
                    : properties.maxBannerImages();
            if (existing.size() >= limit) {
                throw new MediaErrors.LimitExceeded(
                        "At most " + limit + " images are allowed for " + entityType.name().toLowerCase(Locale.ROOT)
                );
            }
            position = existing.stream().mapToInt(MediaAsset::position).max().orElse(-1) + 1;
            primary = existing.isEmpty();
        }

        List<MediaAsset.StoredVariant> storedVariants = new ArrayList<>();
        List<String> uploadedKeys = new ArrayList<>();
        for (ImageProcessor.GeneratedVariant variant : processed.variants()) {
            String objectKey = objectKey(entityType, entityId, assetId, variant);
            try {
                storage.put(objectKey, variant.content(), variant.contentType());
            } catch (RuntimeException exception) {
                cleanupAfterRollback(uploadedKeys);
                metrics.upload(entityType, "failure");
                throw exception;
            }
            uploadedKeys.add(objectKey);
            storedVariants.add(new MediaAsset.StoredVariant(
                    variant.variant(),
                    objectKey,
                    variant.contentType(),
                    variant.checksum(),
                    variant.content().length,
                    variant.width(),
                    variant.height()
            ));
        }

        MediaAsset asset = new MediaAsset(
                assetId,
                entityType,
                entityId,
                position,
                primary,
                processed.contentType(),
                content.length,
                processed.width(),
                processed.height(),
                processed.checksum(),
                sanitizeFilename(originalFilename),
                now,
                List.copyOf(storedVariants)
        );

        try {
            repository.insertAsset(asset);
        } catch (RuntimeException exception) {
            cleanupAfterRollback(uploadedKeys);
            metrics.upload(entityType, "failure");
            throw exception;
        }

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        uploadedKeys.forEach(MediaService.this::deleteQuietly);
                    }
                }

                @Override
                public void afterCommit() {
                    oldKeys.forEach(MediaService.this::deleteQuietly);
                }
            });
        } else {
            oldKeys.forEach(this::deleteQuietly);
        }
        processed.variants().forEach(variant -> metrics.variantGenerated(variant.variant()));
        metrics.upload(entityType, "success");
        return asset;
    }

    @Transactional(readOnly = true)
    public List<MediaAsset> listByEntity(MediaEntityType entityType, UUID entityId) {
        requireEntity(entityType, entityId);
        return repository.findActiveByEntity(entityType, entityId);
    }

    @Transactional(readOnly = true)
    public List<MediaAsset> listByEntities(MediaEntityType entityType, List<UUID> entityIds) {
        if (entityType == null) {
            throw new MediaErrors.InvalidRequest("entityType is required");
        }
        if (entityIds == null || entityIds.isEmpty()) {
            return List.of();
        }
        return repository.findActiveByEntities(entityType, entityIds);
    }

    @Transactional
    public List<MediaAsset> reorder(MediaEntityType entityType, UUID entityId, List<UUID> mediaIds) {
        requireEntity(entityType, entityId);
        if (mediaIds == null) {
            throw new MediaErrors.InvalidRequest("mediaIds is required");
        }
        repository.lockEntity(entityType, entityId);
        List<MediaAsset> existing = repository.findActiveByEntity(entityType, entityId);
        Set<UUID> requested = new LinkedHashSet<>(mediaIds);
        if (requested.size() != mediaIds.size() || requested.size() != existing.size()) {
            throw new MediaErrors.ReorderConflict("Image order must contain every current image exactly once");
        }
        Set<UUID> existingIds = new HashSet<>(existing.stream().map(MediaAsset::id).toList());
        if (!existingIds.equals(requested)) {
            throw new MediaErrors.ReorderConflict("Image order contains unknown images");
        }
        repository.clearPrimary(entityType, entityId);
        for (int index = 0; index < mediaIds.size(); index++) {
            repository.updatePosition(mediaIds.get(index), index, index == 0);
        }
        return repository.findActiveByEntity(entityType, entityId);
    }

    @Transactional
    public void delete(UUID mediaId, MediaEntityType expectedEntityType, UUID expectedEntityId) {
        MediaAsset asset = repository.findActiveById(mediaId)
                .orElseThrow(() -> new MediaErrors.NotFound("Media not found: " + mediaId));
        if (expectedEntityType != null && asset.entityType() != expectedEntityType) {
            throw new MediaErrors.NotFound("Media not found: " + mediaId);
        }
        if (expectedEntityId != null && !asset.entityId().equals(expectedEntityId)) {
            throw new MediaErrors.NotFound("Media not found: " + mediaId);
        }
        repository.lockEntity(asset.entityType(), asset.entityId());
        asset = repository.findActiveById(mediaId)
                .orElseThrow(() -> new MediaErrors.NotFound("Media not found: " + mediaId));
        List<String> keys = variantKeys(asset);
        Instant now = Instant.now();
        repository.markDeleted(mediaId, now);
        if (asset.primary()) {
            List<MediaAsset> remaining = repository.findActiveByEntity(asset.entityType(), asset.entityId());
            if (!remaining.isEmpty()) {
                repository.updatePosition(remaining.get(0).id(), remaining.get(0).position(), true);
            }
        }
        deleteAfterCommit(keys);
        metrics.delete(asset.entityType());
    }

    @Transactional
    public void deleteEntity(MediaEntityType entityType, UUID entityId) {
        requireEntity(entityType, entityId);
        repository.lockEntity(entityType, entityId);
        List<MediaAsset> active = repository.findActiveByEntity(entityType, entityId);
        if (active.isEmpty()) {
            return;
        }
        Instant now = Instant.now();
        List<String> keys = new ArrayList<>();
        for (MediaAsset asset : active) {
            keys.addAll(variantKeys(asset));
            repository.markDeleted(asset.id(), now);
        }
        deleteAfterCommit(keys);
        metrics.delete(entityType);
    }

    @Transactional(readOnly = true)
    public VariantContent getVariant(UUID mediaId, MediaVariant variant) {
        if (variant == null) {
            throw new MediaErrors.InvalidRequest("Unknown media variant");
        }
        MediaAsset asset = repository.findActiveById(mediaId)
                .orElseThrow(() -> new MediaErrors.NotFound("Media not found: " + mediaId));
        MediaAsset.StoredVariant stored = asset.variants().stream()
                .filter(item -> item.variant() == variant)
                .findFirst()
                .orElseThrow(() -> new MediaErrors.NotFound("Media variant not found: " + mediaId));
        byte[] content = storage.get(stored.objectKey());
        return new VariantContent(content, stored.contentType(), stored.checksum());
    }

    private void requireEntity(MediaEntityType entityType, UUID entityId) {
        if (entityType == null) {
            throw new MediaErrors.InvalidRequest("entityType is required");
        }
        if (entityId == null) {
            throw new MediaErrors.InvalidRequest("entityId is required");
        }
    }

    private String objectKey(
            MediaEntityType entityType,
            UUID entityId,
            UUID assetId,
            ImageProcessor.GeneratedVariant variant
    ) {
        return entityType.name().toLowerCase(Locale.ROOT)
                + "/" + entityId
                + "/" + assetId
                + "/" + variant.variant().name().toLowerCase(Locale.ROOT)
                + "." + variant.extension();
    }

    private List<String> variantKeys(MediaAsset asset) {
        return asset.variants().stream().map(MediaAsset.StoredVariant::objectKey).toList();
    }

    private void cleanupAfterRollback(List<String> keys) {
        keys.forEach(this::deleteQuietly);
    }

    private void deleteAfterCommit(List<String> keys) {
        if (keys.isEmpty()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    keys.forEach(MediaService.this::deleteQuietly);
                }
            });
        } else {
            keys.forEach(this::deleteQuietly);
        }
    }

    private void deleteQuietly(String objectKey) {
        try {
            storage.delete(objectKey);
        } catch (RuntimeException exception) {
            logger.warn("Could not delete media object {}: {}", objectKey, exception.getMessage());
        }
    }

    private String sanitizeFilename(String originalFilename) {
        if (originalFilename == null) {
            return null;
        }
        String normalized = originalFilename.trim();
        int slash = Math.max(normalized.lastIndexOf('/'), normalized.lastIndexOf('\\'));
        if (slash >= 0) {
            normalized = normalized.substring(slash + 1);
        }
        if (normalized.isBlank()) {
            return null;
        }
        return normalized.length() > 255 ? normalized.substring(0, 255) : normalized;
    }

    public record VariantContent(byte[] content, String contentType, String checksum) {
    }
}
