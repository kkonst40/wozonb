package com.example.media.repository;

import com.example.media.domain.MediaAsset;
import com.example.media.domain.MediaEntityType;
import com.example.media.domain.MediaVariant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
public class MediaRepository {

    private static final String ASSET_COLUMNS = """
            id, entity_type, entity_id, position, is_primary, content_type, size_bytes,
            width, height, checksum, original_filename, created_at
            """;

    private final JdbcTemplate jdbcTemplate;

    public MediaRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void lockEntity(MediaEntityType entityType, UUID entityId) {
        jdbcTemplate.query(
                "SELECT pg_advisory_xact_lock(hashtext(?))",
                resultSet -> null,
                "media:" + entityType.name() + ":" + entityId
        );
    }

    public List<MediaAsset> findActiveByEntity(MediaEntityType entityType, UUID entityId) {
        List<MediaAsset> assets = jdbcTemplate.query(
                "SELECT " + ASSET_COLUMNS + " FROM media_assets "
                        + "WHERE entity_type = ? AND entity_id = ? AND deleted_at IS NULL "
                        + "ORDER BY position ASC, created_at ASC, id ASC",
                (resultSet, rowNumber) -> mapAsset(resultSet),
                entityType.name(),
                entityId
        );
        return attachVariants(assets);
    }

    public List<MediaAsset> findActiveByEntities(MediaEntityType entityType, Collection<UUID> entityIds) {
        if (entityIds == null || entityIds.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = new ArrayList<>(new java.util.LinkedHashSet<>(entityIds));
        String placeholders = ids.stream().map(id -> "?").collect(Collectors.joining(","));
        List<Object> args = new ArrayList<>();
        args.add(entityType.name());
        args.addAll(ids);
        List<MediaAsset> assets = jdbcTemplate.query(
                "SELECT " + ASSET_COLUMNS + " FROM media_assets "
                        + "WHERE entity_type = ? AND deleted_at IS NULL AND entity_id IN (" + placeholders + ") "
                        + "ORDER BY entity_id ASC, position ASC, created_at ASC, id ASC",
                (resultSet, rowNumber) -> mapAsset(resultSet),
                args.toArray()
        );
        return attachVariants(assets);
    }

    public Optional<MediaAsset> findActiveById(UUID mediaId) {
        List<MediaAsset> assets = jdbcTemplate.query(
                "SELECT " + ASSET_COLUMNS + " FROM media_assets "
                        + "WHERE id = ? AND deleted_at IS NULL",
                (resultSet, rowNumber) -> mapAsset(resultSet),
                mediaId
        );
        if (assets.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(attachVariants(assets).get(0));
    }

    public Set<String> findActiveObjectKeys() {
        return new HashSet<>(jdbcTemplate.queryForList(
                "SELECT v.object_key FROM media_variants v "
                        + "JOIN media_assets a ON a.id = v.media_id "
                        + "WHERE a.deleted_at IS NULL",
                String.class
        ));
    }

    public void insertAsset(MediaAsset asset) {
        Timestamp createdAt = Timestamp.from(asset.createdAt());
        jdbcTemplate.update(
                "INSERT INTO media_assets (id, entity_type, entity_id, position, is_primary, "
                        + "content_type, size_bytes, width, height, checksum, original_filename, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                asset.id(),
                asset.entityType().name(),
                asset.entityId(),
                asset.position(),
                asset.primary(),
                asset.contentType(),
                asset.sizeBytes(),
                asset.width(),
                asset.height(),
                asset.checksum(),
                asset.originalFilename(),
                createdAt
        );
        for (MediaAsset.StoredVariant variant : asset.variants()) {
            jdbcTemplate.update(
                    "INSERT INTO media_variants (media_id, variant, object_key, content_type, "
                            + "checksum, size_bytes, width, height) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    asset.id(),
                    variant.variant().name(),
                    variant.objectKey(),
                    variant.contentType(),
                    variant.checksum(),
                    variant.sizeBytes(),
                    variant.width(),
                    variant.height()
            );
        }
    }

    public void markDeleted(UUID mediaId, Instant deletedAt) {
        jdbcTemplate.update(
                "UPDATE media_assets SET deleted_at = ?, is_primary = FALSE WHERE id = ? AND deleted_at IS NULL",
                Timestamp.from(deletedAt),
                mediaId
        );
    }

    public void updatePosition(UUID mediaId, int position, boolean primary) {
        jdbcTemplate.update(
                "UPDATE media_assets SET position = ?, is_primary = ? WHERE id = ? AND deleted_at IS NULL",
                position,
                primary,
                mediaId
        );
    }

    public void clearPrimary(MediaEntityType entityType, UUID entityId) {
        jdbcTemplate.update(
                "UPDATE media_assets SET is_primary = FALSE "
                        + "WHERE entity_type = ? AND entity_id = ? AND deleted_at IS NULL AND is_primary = TRUE",
                entityType.name(),
                entityId
        );
    }

    private List<MediaAsset> attachVariants(List<MediaAsset> assets) {
        if (assets.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = assets.stream().map(MediaAsset::id).toList();
        String placeholders = ids.stream().map(id -> "?").collect(Collectors.joining(","));
        List<StoredVariantRow> rows = jdbcTemplate.query(
                "SELECT media_id, variant, object_key, content_type, checksum, size_bytes, width, height "
                        + "FROM media_variants WHERE media_id IN (" + placeholders + ")",
                (resultSet, rowNumber) -> new StoredVariantRow(
                        resultSet.getObject("media_id", UUID.class),
                        MediaVariant.valueOf(resultSet.getString("variant")),
                        resultSet.getString("object_key"),
                        resultSet.getString("content_type"),
                        resultSet.getString("checksum"),
                        resultSet.getLong("size_bytes"),
                        resultSet.getInt("width"),
                        resultSet.getInt("height")
                ),
                ids.toArray()
        );
        java.util.Map<UUID, List<MediaAsset.StoredVariant>> variantsByMedia = new java.util.HashMap<>();
        for (StoredVariantRow row : rows) {
            variantsByMedia.computeIfAbsent(row.mediaId(), key -> new ArrayList<>()).add(
                    new MediaAsset.StoredVariant(
                            row.variant(),
                            row.objectKey(),
                            row.contentType(),
                            row.checksum(),
                            row.sizeBytes(),
                            row.width(),
                            row.height()
                    )
            );
        }
        List<MediaAsset> enriched = new ArrayList<>(assets.size());
        for (MediaAsset asset : assets) {
            List<MediaAsset.StoredVariant> variants = variantsByMedia.getOrDefault(asset.id(), List.of());
            enriched.add(new MediaAsset(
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
            ));
        }
        return enriched;
    }

    private MediaAsset mapAsset(ResultSet resultSet) throws SQLException {
        return new MediaAsset(
                resultSet.getObject("id", UUID.class),
                MediaEntityType.valueOf(resultSet.getString("entity_type")),
                resultSet.getObject("entity_id", UUID.class),
                resultSet.getInt("position"),
                resultSet.getBoolean("is_primary"),
                resultSet.getString("content_type"),
                resultSet.getLong("size_bytes"),
                resultSet.getInt("width"),
                resultSet.getInt("height"),
                resultSet.getString("checksum"),
                resultSet.getString("original_filename"),
                resultSet.getTimestamp("created_at").toInstant(),
                List.of()
        );
    }

    private record StoredVariantRow(
            UUID mediaId,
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
