# media-service

## Role

Owns media metadata, ownership links and image variants; stores original files and
derived variants in MinIO (`media` bucket). PostgreSQL `mediadb` (`media_assets`,
`media_variants`); Flyway `V1`. Internal-only HTTP API (`/internal/media`); BFF is the
only caller and serves public `/api/media/**`. `product-service`, `customer-service`,
`seller-service` stay source of truth for their entities; no Kafka. App port `8080`;
Compose publishes `8090`.

## HTTP API

All `/internal/**` require `Authorization: Bearer <MEDIA_SERVICE_TOKEN>`.

- `POST /internal/media?entityType=PRODUCT|SELLER|CUSTOMER|SITE_BANNER&entityId=`
  multipart `file` -> `201` `MediaAssetResponse` (`id`, `entityType`, `entityId`,
  `position`, `primary`, `contentType`, `sizeBytes`, `width`, `height`, `checksum`,
  `originalFilename`, `createdAt`, `variants`). JPEG/PNG/WebP magic bytes only; max
  5 MB, 40 MP, 10 images per `PRODUCT`/`SITE_BANNER`; `SELLER`/`CUSTOMER` replace the
  previous image. MinIO objects are written before DB insert; rollback cleans new
  objects, commit deletes replaced objects.
- `GET /internal/media?entityType=&entityIds=id1,id2` batch list (or
  `GET /internal/media/entity/{entityType}/{entityId}`) ordered by position.
- `PUT /internal/media/order` `{entityType, entityId, mediaIds}` -> ordered list;
  must contain every current image exactly once (`409 media_order_conflict`); first
  image becomes primary. Primary switch clears old primary first (unique partial index).
- `DELETE /internal/media/{mediaId}?entityType=&entityId=` (optional entity check) and
  `DELETE /internal/media/entity/{entityType}/{entityId}` -> `204`; soft-deletes rows,
  promotes next primary, deletes MinIO objects after commit.
- `GET /internal/media/{mediaId}/variants/{original|large|medium|thumb}` -> bytes
  with `Content-Type`, `ETag`, `Cache-Control: immutable`, `X-Content-Type-Options`.
  Variants: `LARGE` max 1920 px, `MEDIUM` 800 px, `THUMB` 256 px (longest side, no
  upscaling). Derived variants are re-encoded (PNG/alpha -> PNG, JPEG/opaque WebP ->
  JPEG) and strip metadata; original bytes/content-type kept.

Errors: `ProblemDetail + code` - `invalid_image` 400, `validation_error` 400,
`media_too_large` 413, `unsupported_media_type` 415, `media_order_conflict` 409,
`media_limit_exceeded` 409, `media_not_found` 404, `storage_unavailable` 503.

## Code map

- `api/` - `InternalMediaController`, `InternalAuthFilter`, `MediaExceptionHandler`, DTOs.
- `application/` - `MediaService` (locks per entity via advisory lock, transactions,
  commit/rollback object cleanup), `MediaOrphanReconciler` (scheduled MinIO orphan
  cleanup with grace period), `ImageProcessor` (magic bytes, decode, cap pixels,
  variants), `MediaMetrics`, `MediaErrors`.
- `domain/` - `MediaEntityType`, `MediaVariant`, `MediaAsset`.
- `repository/` - `MediaRepository` (JdbcTemplate, variant hydration).
- `storage/` - `MediaStorage` port + `MinioMediaStorage` (bucket auto-create, object
  list/put/get/delete).

## Config

`SPRING_DATASOURCE_*`, `MEDIA_SERVICE_TOKEN`, `MEDIA_MAX_FILE_BYTES` (5242880),
`MEDIA_MAX_IMAGE_PIXELS` (40000000), `MEDIA_MAX_PRODUCT_IMAGES` (10),
`MEDIA_MAX_BANNER_IMAGES` (10), `MEDIA_MAX_FILE_SIZE`/`MEDIA_MAX_REQUEST_SIZE`
(multipart), `MINIO_ENDPOINT`, `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD`,
`MINIO_BUCKET` (`media`), `MEDIA_ORPHAN_CLEANUP_ENABLED` (true),
`MEDIA_ORPHAN_CLEANUP_GRACE_PERIOD` (1h), `MEDIA_ORPHAN_CLEANUP_INTERVAL` (1h),
`MEDIA_ORPHAN_CLEANUP_INITIAL_DELAY` (1m), `OTEL_EXPORTER_OTLP_*`. Actuator
`health,info,prometheus`.

## Metrics

`media.uploads{entity,result}`, `media.variants.generated{variant}`,
`media.deletes{entity}`, `media.orphans.deleted`, `media.orphans.delete.failures`;
fixed labels only (no ids/URIs). Prometheus job `media-service`; prefix `media_`.

## Tests

`./mvnw test` (`mvnw.cmd test`). `ImageProcessorTest` and
`MediaOrphanReconcilerTest` (unit); integration tests use `TestcontainersConfiguration`
(`postgres:18`, `grafana/otel-lgtm:0.41.2`, `bitnamilegacy/minio` on port 9000,
`@DynamicPropertySource` for endpoint) and cover upload/list/reorder/delete,
single-image replace, internal token, validation, variant serving and orphan cleanup
against real MinIO/Postgres. MinIO/Postgres containers need Docker.

## Gotchas

- Never expose MinIO or media-service directly to browser; BFF owns `/api/media/**`,
  role checks and entity ownership checks.
- `product-service` delete is soft; images stay linked for restore.
- Orphan reconciler deletes only MinIO objects without an active `media_variants`
  row after grace period; it does not physically purge soft-deleted DB rows,
  repair missing objects, or verify entity existence in other services.
- WebP decoding uses TwelveMonkeys ImageIO; derived variants for WebP are PNG/JPEG.
- MinIO Java SDK 9.x needs `okhttp-jvm` explicitly (Spring Boot/OTel okhttp 5).
- Keep Flyway migrations additive; never edit applied `V1`.
