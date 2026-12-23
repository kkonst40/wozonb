# Контракт `seller-service`

Сервис-справочник продавцов. Хранит профили в PostgreSQL (`sellerdb`) и отдаёт
HTTP/JSON API; BFF проксирует админские операции. Порт приложения — `8080`, в
Compose опубликован на `8089`. Java-адаптер: `bff/.../seller/SellerClient.java`.

## Аутентификация

Все запросы к `/v1/sellers/**` требуют:

```text
Authorization: Bearer local-dev-token
Accept: application/json
```

Значение токена задаётся `SELLER_SERVICE_TOKEN`; в локальном Compose —
`local-dev-token`. `GET /healthz` и `/actuator/**` открыты.

## Модель продавца

```json
{
  "sellerId": "77777777-7777-4777-8777-777777777777",
  "name": "Demo Seller 7777",
  "email": "seller-77777777-7777-4777-8777-777777777777@example.com",
  "createdAt": "2026-01-01T00:00:00Z",
  "updatedAt": "2026-01-01T00:00:00Z"
}
```

`email` уникален без учёта регистра: сервис выполняет trim и lowercase. `email` —
максимум 320 символов, `name` обязателен, максимум 200 символов (trim).

## Endpoints

### `POST /v1/sellers`

```json
{
  "name": "Alice Shop",
  "email": "alice@example.com",
  "password": "qwerty"
}
```

`password` обязателен (новый пароль: непустой, 6–72 байта UTF-8; не trim'ится),
хранится только как BCrypt-хеш. Успех — `201 Created`, заголовок
`Location: /v1/sellers/{sellerId}` и профиль в теле ответа (без хеша и
`authVersion`). `Idempotency-Key` не требуется. Повтор с существующим email —
`409 duplicate_email`, невалидный пароль — `400 validation_error`.

### `POST /v1/sellers/authenticate`

```json
{
  "email": "seller-77777777-7777-4777-8777-777777777777@example.com",
  "password": "qwerty"
}
```

Успех — `200` и профиль с `authVersion`:

```json
{
  "sellerId": "77777777-7777-4777-8777-777777777777",
  "name": "Demo Seller 7777",
  "email": "seller-77777777-7777-4777-8777-777777777777@example.com",
  "createdAt": "2026-01-01T00:00:00Z",
  "updatedAt": "2026-01-01T00:00:00Z",
  "authVersion": 0
}
```

Неизвестный email и неверный пароль дают одинаковый `401 invalid_credentials`
(для неизвестного email выполняется dummy-проверка BCrypt).

### `PUT /v1/sellers/{sellerId}/password`

```json
{
  "currentPassword": "qwerty",
  "newPassword": "new-secret"
}
```

Проверяет текущий пароль, обновляет BCrypt-хеш, увеличивает `authVersion` и в
одной транзакции отзывает все refresh-сессии продавца. Успех — `204`. Неверный
текущий пароль — `400 invalid_current_password`; неизвестный продавец —
`404 seller_not_found`; новый пароль не проходит политику —
`400 validation_error`.

### Refresh-сессии

Используются BFF для ротации/отзыва refresh-JWT; все endpoint'ы требуют сервисный
Bearer-токен.

- `POST /v1/sellers/auth-sessions` — `{sellerId, sessionId, tokenId, authVersion,
  expiresAt}` → `204`; создаёт запись refresh-сессии (`revokedAt=null`). Неизвестный
  продавец — `404 seller_not_found`, несовпадение `authVersion` —
  `401 invalid_credentials`, `expiresAt` в прошлом — `400 validation_error`.
- `POST /v1/sellers/auth-sessions/rotate` — `{sellerId, sessionId, oldTokenId,
  newTokenId, authVersion, newExpiresAt}` → `200 SellerAuthResponse` (профиль +
  `authVersion`). В одной транзакции помечает старый токен отозванным и создаёт
  новый в той же `sessionId`. Просроченный/неизвестный/отозванный токен, неверный
  `authVersion` или несовпадение владельца/сессии → `401 invalid_refresh_token`.
  Повтор уже отозванного `oldTokenId` (replay) дополнительно отзывает все токены
  этой `sessionId` (изменение сохраняется несмотря на `401`).
- `POST /v1/sellers/auth-sessions/revoke` — `{sellerId, sessionId}` → `204`,
  идемпотентно отзывает все активные refresh-токены сессии.
- `POST /v1/sellers/auth-state` — `{sellerId, sessionId, authVersion}` → `200
  {"active": true|false}`. `true`, только если продавец существует, его текущий
  `authVersion` совпадает, и есть неотозванная неистёкшая сессия с тем же
  `sellerId`/`sessionId`/`authVersion`. Всегда `200`, не `404`.

### `GET /v1/sellers/{sellerId}`

Возвращает профиль. Неизвестный валидный UUID — `404 seller_not_found`.
Невалидный UUID — `400 validation_error`.

### `GET /v1/sellers/by-email?email=...`

Поиск продавца по email. Email нормализуется (trim + lowercase) и валидируется.
Значение query-параметра `email` должно быть URL-encoded (`+` → `%2B`,
`@` → `%40`): незакодированный `+` в query-string декодируется сервлетом как
пробел. Успех — `200` и `SellerResponse`; неизвестный email — `404 seller_not_found`,
некорректный — `400 validation_error`. Требует тот же Bearer-токен, что и
остальные `/v1/sellers/**`.

### `GET /v1/sellers?page=0&size=20`

Пагинированный список, сортировка `createdAt DESC` (при равенстве — по
`sellerId ASC`). `page >= 0`, `1 <= size <= 100`, по умолчанию `size=20`.

```json
{
  "items": [
    {
      "sellerId": "77777777-7777-4777-8777-777777777777",
      "name": "Demo Seller 7777",
      "email": "seller-77777777-7777-4777-8777-777777777777@example.com",
      "createdAt": "2026-01-01T00:00:00Z",
      "updatedAt": "2026-01-01T00:00:00Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

### `PUT /v1/sellers/{sellerId}`

Полная замена `name` и `email`:

```json
{
  "name": "Alice Shop Updated",
  "email": "alice.new@example.com"
}
```

Успех — `200` и обновлённый профиль. Неизвестный id — `404 seller_not_found`;
email занят другим продавцом — `409 duplicate_email`. `DELETE` не поддерживается.

### Служебные endpoints

- `GET /healthz` → `{"status":"ok"}`.
- `GET /actuator/health`, `GET /actuator/prometheus` — стандартный Actuator.

## Ошибки

Формат — `ProblemDetail` (`application/problem+json`) с полем `code`, как в
`order-service`/`product-service`/`customer-service`:

```json
{
  "type": "about:blank",
  "title": "Not Found",
  "status": 404,
  "detail": "Seller not found: 77777777-7777-4777-8777-777777777777",
  "code": "seller_not_found"
}
```

| HTTP | code | Когда |
| --- | --- | --- |
| `400` | `validation_error` | невалидный UUID, email, имя, пароль, тело или параметры пагинации |
| `400` | `invalid_current_password` | неверный текущий пароль при смене |
| `401` | `unauthorized` | отсутствует/неверный Bearer-токен |
| `401` | `invalid_credentials` | неверный email/пароль при authenticate или несовпадение `authVersion` сессии |
| `401` | `invalid_refresh_token` | refresh-токен просрочен/отозван/не соответствует владельцу или версии |
| `404` | `seller_not_found` | продавец не найден |
| `409` | `duplicate_email` | email уже занят |

## Данные и миграции

- `V1__create_sellers.sql` — таблица `sellers` (`password_hash`, `auth_version`) и
  таблица `seller_refresh_sessions` (`token_id`, `session_id`, `seller_id`,
  `auth_version`, `expires_at`, `created_at`, `revoked_at`) с индексами.

Production-миграции не содержат демо-данных. Интеграционные тесты подключают
тестовые Flyway-локации `classpath:db/testdata` и фикстуру
`V2__seed_test_data.sql` с продавцами (пароль `qwerty`):

- `77777777-7777-4777-8777-777777777777` — Demo Seller 7777;
- `88888888-8888-4888-8888-888888888888` — Demo Seller 8888;
- `99999999-9999-4999-8999-999999999999` — Demo Seller 9999;
- `aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa` — Demo Seller AAAA.

Демо-продавцов для локального стека создаёт скрипт `scripts/seed-demo-data.*`.
Пароль/хеш не возвращаются в `SellerResponse` и не логируются.

## Связи с другими сервисами

- BFF вызывает `seller-service` для `/api/admin/sellers/**` и для кабинета
  продавца (`POST /api/seller/auth/login` через `POST /v1/sellers/authenticate`,
  refresh/сессии, `GET/PUT /api/seller/me`, смена пароля) с сервисным Bearer-токеном
  (`SELLER_SERVICE_URL`, `SELLER_SERVICE_TOKEN`).
- `product-service` синхронно вызывает `seller-service` `GET /v1/sellers/{sellerId}`
  при создании товара, чтобы проверить существование продавца. Неизвестный
  продавец → `404 seller_not_found`, недоступность → `503 seller_directory_unavailable`.
- При обновлении товара `sellerId` не меняется и повторно не проверяется.
- Kafka, outbox и остальные синхронные вызовы других сервисов отсутствуют.

## Конфигурация

| Env | Назначение |
| --- | --- |
| `SPRING_DATASOURCE_URL` | JDBC URL `sellerdb` |
| `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | доступ к PostgreSQL |
| `SELLER_SERVICE_TOKEN` | ожидаемый Bearer-токен |
| `AUTH_BCRYPT_STRENGTH` | BCrypt cost (`app.auth.bcrypt-strength`, по умолчанию `12`) |
| `OTEL_EXPORTER_OTLP_ENDPOINT` / `OTEL_EXPORTER_OTLP_PROTOCOL` | OpenTelemetry |

## Метрики

- `sellers.created` → `sellers_created_total` (recording rule из `sellers_total`);
- `sellers.updated` → `sellers_updated_total`;
- `sellers.lookup` → `sellers_lookup_total{result=found|not_found}`.
