CREATE TABLE media_assets (
    id                UUID PRIMARY KEY,
    entity_type       VARCHAR(32) NOT NULL,
    entity_id         UUID NOT NULL,
    position          INTEGER NOT NULL,
    is_primary        BOOLEAN NOT NULL DEFAULT FALSE,
    content_type      VARCHAR(64) NOT NULL,
    size_bytes        BIGINT NOT NULL CHECK (size_bytes > 0),
    width             INTEGER NOT NULL CHECK (width > 0),
    height            INTEGER NOT NULL CHECK (height > 0),
    checksum          VARCHAR(64) NOT NULL,
    original_filename VARCHAR(255),
    created_at        TIMESTAMPTZ NOT NULL,
    deleted_at        TIMESTAMPTZ
);

CREATE INDEX idx_media_assets_entity
    ON media_assets (entity_type, entity_id)
    WHERE deleted_at IS NULL;

CREATE UNIQUE INDEX uq_media_assets_primary
    ON media_assets (entity_type, entity_id)
    WHERE is_primary = TRUE AND deleted_at IS NULL;

CREATE TABLE media_variants (
    media_id     UUID NOT NULL REFERENCES media_assets (id) ON DELETE CASCADE,
    variant      VARCHAR(16) NOT NULL,
    object_key   VARCHAR(512) NOT NULL UNIQUE,
    content_type VARCHAR(64) NOT NULL,
    checksum     VARCHAR(64) NOT NULL,
    size_bytes   BIGINT NOT NULL CHECK (size_bytes > 0),
    width        INTEGER NOT NULL CHECK (width > 0),
    height       INTEGER NOT NULL CHECK (height > 0),
    PRIMARY KEY (media_id, variant)
);
