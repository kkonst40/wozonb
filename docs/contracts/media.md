# Контракт `media-service`

Сервис хранит файлы изображений в MinIO (bucket `media`) и метаданные/варианты в
PostgreSQL `mediadb` (Flyway `V1`: `media_assets`, `media_variants`). Наружу не
публикуется: браузер получает изображения только через BFF (`/api/media/**`).
Внутренние ручки требуют `Authorization: Bearer <MEDIA_SERVICE_TOKEN>`.

Типы сущностей: `PRODUCT`, `SELLER`, `CUSTOMER`, `SITE_BANNER`.
- `PRODUCT`, `SITE_BANNER` — несколько изображений (до 10), порядок и главное фото.
- `SELLER`, `CUSTOMER` — одно изображение; новая загрузка заменяет предыдущую.

## Ограничения и обработка

- Форматы: JPEG, PNG, WebP; определяются по magic bytes (расширение/Content-Type
  клиента не доверяются). SVG/HTML и прочее — `415 unsupported_media_type`.
- Размер файла до 5 МБ (5 242 880 байт), не более 40 Мп пикселей; 5 МБ+ →
  `413 media_too_large`, битое изображение → `400 invalid_image`.
- Варианты (`ORIGINAL`, `LARGE`, `MEDIUM`, `THUMB`) генерируются синхронно при
  загрузке; `LARGE`/`MEDIUM`/`THUMB` ограничивают длинную сторону 1920/800/256 px,
  без апскейла. Производные варианты перекодируются: PNG или изображение с альфой →
  PNG, JPEG или непрозрачный WebP → JPEG; метаданные производных очищаются.
  `ORIGINAL` хранит исходные байты и content-type.
- Объекты MinIO: `<entity>/<entityId>/<mediaId>/<variant>.<ext>`.
- Смена главного/порядка и лимит количества выполняются под advisory lock по
  сущности; замена одиночного изображения и удаление удаляют старые объекты
  best-effort после коммита, а новые объекты — при откате.
- Фоновый reconciler (`MediaOrphanReconciler`) раз в `orphan-cleanup-interval` (1h)
  обходит все объекты MinIO и удаляет объекты старше `orphan-cleanup-grace-period`
  (1h), для которых нет активной строки в `media_variants`
  (`media_assets.deleted_at IS NULL`). Grace-period защищает незавершённые загрузки;
  ошибки листинга/удаления логируются и не прерывают обход остальных объектов.
  Метаданные soft-deleted записей не чистятся, отсутствующие объекты у активных
  записей не восстанавливаются.

## Внутренние endpoint'ы

### `POST /internal/media?entityType=&entityId=`

`multipart/form-data`, часть `file`. Ответ `201`:

```json
{
  "id": "99999999-9999-4999-8999-999999999999",
  "entityType": "PRODUCT",
  "entityId": "44444444-4444-4444-4444-444444444444",
  "position": 0,
  "primary": true,
  "contentType": "image/png",
  "sizeBytes": 4786,
  "width": 1200,
  "height": 600,
  "checksum": "sha256hex",
  "originalFilename": "photo.png",
  "createdAt": "2026-12-21T12:00:00Z",
  "variants": {
    "ORIGINAL": {"key": "ORIGINAL", "contentType": "image/png", "checksum": "...", "sizeBytes": 4786, "width": 1200, "height": 600},
    "LARGE": {"key": "LARGE", "contentType": "image/png", "checksum": "...", "sizeBytes": 3353, "width": 1200, "height": 600},
    "MEDIUM": {"key": "MEDIUM", "contentType": "image/png", "checksum": "...", "sizeBytes": 1234, "width": 800, "height": 400},
    "THUMB": {"key": "THUMB", "contentType": "image/png", "checksum": "...", "sizeBytes": 456, "width": 256, "height": 128}
  }
}
```

### `GET /internal/media?entityType=&entityIds=id1,id2`

Список активных изображений (упорядочен по `entityId`, затем `position`) для
нескольких сущностей; ответ — массив `MediaAssetResponse`. Пустой `entityIds` — `[]`.

### `GET /internal/media/entity/{entityType}/{entityId}`

Список активных изображений одной сущности (по `position`, затем `createdAt`, `id`).

### `PUT /internal/media/order`

Тело `{entityType, entityId, mediaIds: ["..."]}` — должен содержать все текущие
изображения сущности ровно один раз; первый элемент становится главным. Ответ `200`
— упорядоченный массив. Несовпадение состава → `409 media_order_conflict`.

### `DELETE /internal/media/{mediaId}?entityType=&entityId=`

Мягкое удаление (`204`); если переданы `entityType`/`entityId`, изображение должно
им принадлежать. Если удалён главный кадр, главным становится следующий по порядку.
Объекты MinIO удаляются после коммита. Неизвестный id/чужая сущность → `404 media_not_found`.

### `DELETE /internal/media/entity/{entityType}/{entityId}`

Удаляет все активные изображения сущности (`204`), в том числе для очистки аватара/логотипа.

### `GET /internal/media/{mediaId}/variants/{variant}`

`variant`: `original`, `large`, `medium`, `thumb`. Возвращает байты с `Content-Type`
варианта, `ETag` (sha256), `Cache-Control: public, max-age=31536000, immutable`,
`X-Content-Type-Options: nosniff`. Неизвестный id/вариант → `404 media_not_found`,
неизвестное имя варианта → `400 validation_error`.

## Ошибки

Формат `ProblemDetail + code`:

| HTTP | code | Когда |
| --- | --- | --- |
| 400 | `invalid_image` | пустой/битый файл, неподдерживаемая геометрия |
| 400 | `validation_error` | неверные параметры/вариант/multipart |
| 401 | `unauthorized` | нет/неверный сервисный Bearer-токен |
| 404 | `media_not_found` | нет актива, варианта или сущность не совпадает |
| 409 | `media_limit_exceeded` | превышен лимит изображений (10 для товара/баннеров) |
| 409 | `media_order_conflict` | `mediaIds` не совпадает с текущим составом |
| 413 | `media_too_large` | файл больше лимита или multipart-лимита |
| 415 | `unsupported_media_type` | не JPEG/PNG/WebP по magic bytes |
| 503 | `storage_unavailable` | MinIO недоступен (`Retry-After: 1`) |

## Конфигурация

`SPRING_DATASOURCE_URL/USERNAME/PASSWORD`, `MEDIA_SERVICE_TOKEN`,
`MEDIA_MAX_FILE_BYTES=5242880`, `MEDIA_MAX_IMAGE_PIXELS=40000000`,
`MEDIA_MAX_PRODUCT_IMAGES=10`, `MEDIA_MAX_BANNER_IMAGES=10`,
`MEDIA_MAX_FILE_SIZE=5MB`, `MEDIA_MAX_REQUEST_SIZE=6MB`, `MINIO_ENDPOINT`,
`MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD`, `MINIO_BUCKET=media`,
`MEDIA_ORPHAN_CLEANUP_ENABLED=true`, `MEDIA_ORPHAN_CLEANUP_GRACE_PERIOD=1h`,
`MEDIA_ORPHAN_CLEANUP_INTERVAL=1h`, `MEDIA_ORPHAN_CLEANUP_INITIAL_DELAY=1m`.
