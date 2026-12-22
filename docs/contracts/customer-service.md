# Контракт `customer-service`

Сервис-справочник клиентов. Хранит профили в PostgreSQL (`customerdb`), отдаёт
HTTP/JSON API и используется `notification-service` для синхронного получения
email получателя. Порт приложения — `8080`, в Compose опубликован на `8085`.
Java-адаптер: `notification-service/.../customer/HttpCustomerDirectory.java`.

## Аутентификация

Все запросы к `/v1/customers/**` требуют:

```text
Authorization: Bearer local-dev-token
Accept: application/json
```

Значение токена задаётся `CUSTOMER_SERVICE_TOKEN`; в локальном Compose —
`local-dev-token`. `GET /healthz` и `/actuator/**` открыты.

## Модель клиента

```json
{
  "customerId": "44444444-4444-4444-4444-444444444444",
  "email": "customer-44444444-4444-4444-4444-444444444444@example.com",
  "name": "Demo Customer 4444",
  "createdAt": "2026-01-01T00:00:00Z",
  "updatedAt": "2026-01-01T00:00:00Z"
}
```

`email` уникален без учёта регистра: сервис выполняет trim и lowercase. `name`
nullable, максимум 200 символов. `email` — максимум 320 символов. Лимиты длины
проверяются после trim (и lowercase для email): пробелы по краям не отбрасывают
валидное значение, а пустое или превышающее лимит после trim значение даёт
`400 validation_error`. `name` из одних пробелов нормализуется в `null`.

Грамматика `email` (проверяется после trim + lowercase, без пробелов):

- локальная часть — 1–64 символа: ASCII-буквы/цифры и
  ``!#$%&'*+/=?^_`{|}~-``; точка допустима только между непустыми фрагментами
  (без ведущей, хвостовой и двойных точек);
- домен — до 255 символов, метки 1–63 символа из ASCII-букв/цифр/дефиса, без
  дефиса в начале/конце; минимум одна точка, TLD — 2–63 ASCII-буквы;
- примеры валидных: `alice+tag@example.com`, `first.last@sub.example.co.uk`;
  невалидных: `a@b..com`, `a@b.c.`, `a@-b.com`, `a..b@example.com`.

## Endpoints

### `POST /v1/customers`

```json
{
  "email": "alice@example.com",
  "name": "Alice",
  "password": "qwerty"
}
```

`password` обязателен (новый пароль: непустой, 6–72 байта UTF-8; не trim'ится),
хранится только как BCrypt-хеш. Успех — `201 Created`, заголовок
`Location: /v1/customers/{customerId}` и профиль в теле ответа (без хеша и
`authVersion`). `Idempotency-Key` не требуется. Повтор с существующим email —
`409 duplicate_email`, невалидный пароль/email — `400 validation_error`.

### `POST /v1/customers/authenticate`

```json
{
  "email": "alice@example.com",
  "password": "qwerty"
}
```

Успех — `200` и профиль с `authVersion`:

```json
{
  "customerId": "44444444-4444-4444-4444-444444444444",
  "email": "alice@example.com",
  "name": "Alice",
  "createdAt": "2026-01-01T00:00:00Z",
  "updatedAt": "2026-01-01T00:00:00Z",
  "authVersion": 0
}
```

Неизвестный email и неверный пароль дают одинаковый `401 invalid_credentials`
(для неизвестного email выполняется dummy-проверка BCrypt).

### `PUT /v1/customers/{customerId}/password`

```json
{
  "currentPassword": "qwerty",
  "newPassword": "new-secret"
}
```

Проверяет текущий пароль, обновляет BCrypt-хеш, увеличивает `authVersion` и в
одной транзакции отзывает все refresh-сессии клиента. Успех — `204`. Неверный
текущий пароль — `400 invalid_current_password`; неизвестный клиент —
`404 customer_not_found`; новый пароль не проходит политику —
`400 validation_error`.

### Refresh-сессии

Используются BFF для ротации/отзыва refresh-JWT; все endpoint'ы требуют сервисный
Bearer-токен.

- `POST /v1/customers/auth-sessions` — `{customerId, sessionId, tokenId, authVersion,
  expiresAt}` → `204`; создаёт запись refresh-сессии (`revokedAt=null`). Неизвестный
  клиент — `404 customer_not_found`, несовпадение `authVersion` —
  `401 invalid_credentials`, `expiresAt` в прошлом — `400 validation_error`.
- `POST /v1/customers/auth-sessions/rotate` — `{customerId, sessionId, oldTokenId,
  newTokenId, authVersion, newExpiresAt}` → `200 CustomerAuthResponse` (профиль +
  `authVersion`). В одной транзакции помечает старый токен отозванным и создаёт
  новый в той же `sessionId`. Просроченный/неизвестный/отозванный токен, неверный
  `authVersion` или несовпадение владельца/сессии → `401 invalid_refresh_token`.
  Повтор уже отозванного `oldTokenId` (replay) дополнительно отзывает все токены
  этой `sessionId` (изменение сохраняется несмотря на `401`).
- `POST /v1/customers/auth-sessions/revoke` — `{customerId, sessionId}` → `204`,
  идемпотентно отзывает все активные refresh-токены сессии.
- `POST /v1/customers/auth-state` — `{customerId, sessionId, authVersion}` → `200
  {"active": true|false}`. `true`, только если клиент существует, его текущий
  `authVersion` совпадает, и есть неотозванная неистёкшая сессия с тем же
  `customerId`/`sessionId`/`authVersion`. Всегда `200`, не `404`.

### `GET /v1/customers/{customerId}`

Возвращает профиль. Неизвестный валидный UUID — `404 customer_not_found`.
Невалидный UUID — `400 validation_error`.

Этот endpoint использует `notification-service`; он читает `customerId` и `email`,
проверяет совпадение запрошенного id и непустой email. Дополнительные поля ответа
игнорируются.

### `GET /v1/customers/by-email?email=...`

Поиск клиента по email (используется админкой/BFF). Email нормализуется
(trim + lowercase) и валидируется. Успех — `200` и `CustomerResponse`; неизвестный
email — `404 customer_not_found`, некорректный или отсутствующий query-параметр
`email` — `400 validation_error`. Требует тот же Bearer-токен, что и остальные
`/v1/customers/**`.

### `GET /v1/customers?page=0&size=20`

Пагинированный список, сортировка `createdAt DESC` (при равенстве — по
`customerId`). `page >= 0`, `1 <= size <= 100`, по умолчанию `size=20`.

```json
{
  "items": [
    {
      "customerId": "44444444-4444-4444-4444-444444444444",
      "email": "customer-44444444-4444-4444-4444-444444444444@example.com",
      "name": "Demo Customer 4444",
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

### `PUT /v1/customers/{customerId}`

Полная замена `email` и `name`:

```json
{
  "email": "alice.new@example.com",
  "name": "Alice Updated"
}
```

Успех — `200` и обновлённый профиль. Неизвестный id — `404`; email занят другим
клиентом — `409 duplicate_email`. `DELETE` не поддерживается.

### Служебные endpoints

- `GET /healthz` → `{"status":"ok"}`.
- `GET /actuator/health`, `GET /actuator/prometheus` — стандартный Actuator.

## Ошибки

Формат — `ProblemDetail` (`application/problem+json`) с полем `code`, как в
`order-service`/`product-service`:

```json
{
  "type": "about:blank",
  "title": "Not Found",
  "status": 404,
  "detail": "Customer not found: 44444444-4444-4444-4444-444444444444",
  "code": "customer_not_found"
}
```

| HTTP | code | Когда |
| --- | --- | --- |
| `400` | `validation_error` | невалидный UUID, email, пароль, тело, отсутствующий параметр или параметры пагинации |
| `400` | `invalid_current_password` | неверный текущий пароль при смене |
| `401` | `unauthorized` | отсутствует/неверный Bearer-токен |
| `401` | `invalid_credentials` | неверный email/пароль при authenticate или несовпадение `authVersion` сессии |
| `401` | `invalid_refresh_token` | refresh-токен просрочен/отозван/не соответствует владельцу или версии |
| `404` | `customer_not_found` | клиент не найден |
| `409` | `duplicate_email` | email уже занят |
| `5xx` | — | внутренняя ошибка; клиент считает статус transient |

`notification-service` классифицирует ошибки по HTTP-статусу: `400/401/404` —
permanent, `5xx` и сетевые ошибки — transient. Поэтому смена формата тела ошибки не
требует изменений в Java-адаптере.

## Auto-provision

Автоматическое создание клиента отсутствует. Неизвестный валидный UUID всегда
возвращает `404`. Клиент должен быть создан через `POST /v1/customers` до
использования его `customerId` в заказе или уведомлении.

Старый JSON-store Go-мока не мигрируется: seed-миграция покрывает демо-клиентов, а
остальные профили нужно создать через API.

## Данные и миграции

- `V1__create_customers.sql` — таблица `customers` (`password_hash`, `auth_version`) и
  таблица `customer_refresh_sessions` (`token_id`, `session_id`, `customer_id`,
  `auth_version`, `expires_at`, `created_at`, `revoked_at`) с индексами.
- `V2__seed_demo_customers.sql` — демо-клиенты с паролем `qwerty` (BCrypt):
  - `33333333-3333-3333-3333-333333333333`;
  - `44444444-4444-4444-4444-444444444444`.

Для демо миграции `V1`/`V2` были изменены in-place (данных в проде нет; локальные
volume'ы пересоздаются). Пароль/хеш не возвращаются в `CustomerResponse` и не
логируются.

## Конфигурация

| Env | Назначение |
| --- | --- |
| `SPRING_DATASOURCE_URL` | JDBC URL `customerdb` |
| `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | доступ к PostgreSQL |
| `CUSTOMER_SERVICE_TOKEN` | ожидаемый Bearer-токен |
| `AUTH_BCRYPT_STRENGTH` | BCrypt cost (`app.auth.bcrypt-strength`, по умолчанию `12`) |
| `OTEL_EXPORTER_OTLP_ENDPOINT` / `OTEL_EXPORTER_OTLP_PROTOCOL` | OpenTelemetry |
