# AGENTS.md - seller-service

## Role

Seller directory system of record. Stores seller profiles, BCrypt password hashes and
refresh-session rows in PostgreSQL (`sellerdb`) and serves admin CRUD, password login
and session lifecycle APIs. App port `8080`; Compose publishes it on host `8089`.
No Kafka, no outbox, no calls to other services.

## HTTP API

Base path `/v1/sellers`; every endpoint requires
`Authorization: Bearer local-dev-token` (`SELLER_SERVICE_TOKEN`).

- `POST /` — creates a seller from `{name, email, password}`; `201` + `Location`;
  duplicate normalized email -> `409 duplicate_email`; password policy violation ->
  `400 validation_error`.
- `POST /authenticate` — `{email, password}` -> `200` flat
  `{sellerId, name, email, createdAt, updatedAt, authVersion}`; unknown email or wrong
  password -> identical `401 invalid_credentials` (unknown email runs a dummy BCrypt check).
- `PUT /{sellerId}/password` — `{currentPassword, newPassword}` -> `204`; wrong current ->
  `400 invalid_current_password`; unknown -> `404 seller_not_found`; invalid new password
  -> `400 validation_error`; bumps `authVersion` and revokes all seller sessions atomically.
- `POST /auth-sessions` — `{sellerId, sessionId, tokenId, authVersion, expiresAt}` -> `204`;
  unknown seller `404 seller_not_found`, version mismatch `401 invalid_credentials`,
  non-future expiry `400 validation_error`.
- `POST /auth-sessions/rotate` — `{sellerId, sessionId, oldTokenId, newTokenId, authVersion,
  newExpiresAt}` -> `200 SellerAuthResponse`; atomically revokes old token and inserts new
  token. Missing/mismatched/expired/revoked tokens -> `401 invalid_refresh_token`; replay
  revokes the whole session family; seller/version mismatch revokes all seller sessions;
  those revocations are committed even though `401` is returned.
- `POST /auth-sessions/revoke` — `{sellerId, sessionId}` -> `204`, idempotent revoke.
- `POST /auth-state` — `{sellerId, sessionId, authVersion}` -> `200 {"active": boolean}`;
  always `200`, never `404`.
- `GET /{sellerId}`, `GET /by-email?email=...`, `GET /?page=0&size=20` (sorted
  `createdAt DESC`, `sellerId ASC`), `PUT /{sellerId}` — unchanged profile CRUD.
- `GET /healthz` — compatibility health (`{"status":"ok"}`); actuator exposes
  `health,info,prometheus`.

Normal responses contain `sellerId, name, email, createdAt, updatedAt` and never expose
`passwordHash`/`authVersion`; only `SellerAuthResponse` exposes `authVersion`. Errors are
`ProblemDetail` plus `code`: `validation_error`, `unauthorized`, `seller_not_found`,
`duplicate_email`, `invalid_credentials`, `invalid_refresh_token`, `invalid_current_password`.
There is no delete endpoint.

## Code map

- `api/` — `SellerController`, `SellerMapper`, `SellerExceptionHandler`, DTOs,
  `HealthController`.
- `application/` — `SellerService` (profile CRUD/create hashing), `SellerAuthService`
  (authenticate/change password/sessions), validation, commands/results, exceptions,
  `SellerMetrics`.
- `domain/` — `SellerEntity`, `SellerRefreshSessionEntity`; `repository/` — Spring Data
  `SellerRepository`, `SellerRefreshSessionRepository` (pessimistic token lock + bulk revokes).
- `config/` — Bearer interceptor, MVC registration, `AuthConfiguration` (BCrypt bean).

## Data

Flyway `V1` creates `sellers` (`password_hash`, `auth_version`) and
`seller_refresh_sessions` (indexed on `seller_id`, `session_id`, `expires_at`, FK cascade);
`V2` seeds demo sellers `7777...`, `8888...`, `9999...`, `aaaa...` matching product demo
catalog `seller_id`s; all demo passwords are `qwerty`. Schema is Flyway-owned; edit in
place only because no prod data exists, otherwise add the next migration.

## Config

`SPRING_DATASOURCE_URL/USERNAME/PASSWORD` (defaults point to local `sellerdb`),
`SELLER_SERVICE_TOKEN` (default `local-dev-token`), `AUTH_BCRYPT_STRENGTH` (default `12`;
`app.auth.bcrypt-strength`; test profile uses `4`), `OTEL_EXPORTER_OTLP_*`,
`server.port=8080`. Actuator exposes `health,info,prometheus`.

## Tests

`./mvnw test` (Windows `mvnw.cmd test`). Integration tests use
`TestcontainersConfiguration` with `postgres:18` and `grafana/otel-lgtm:0.41.2`;
Docker is required. Unit-only:
`mvnw.cmd -Dtest=SellerServiceTest,SellerAuthServiceTest,SellerExceptionHandlerTest,SellerMapperTest,SellerAuthInterceptorTest test`.
Contract fixture: `src/test/resources/contracts/seller-response.json`.

## Gotchas

- There is no auto-provision: unknown sellers return `404`. Callers must create a
  seller before using its `sellerId` in admin flows.
- Email is trimmed and lowercased before uniqueness checks; `name` is required and
  trimmed, max 200 chars. Passwords are never trimmed: required, not blank, min 6 Java
  chars, max 72 UTF-8 bytes; BCrypt hashes are stored only.
- Password/session changes use `noRollbackFor` on rotation failures so replay/version
  revocations commit; keep that behavior when editing transactions.
- `product-service` синхронно вызывает `GET /v1/sellers/{sellerId}` этого сервиса
  при создании товара; неизвестный продавец возвращает `404 seller_not_found`.
  Обновление товара `sellerId` не меняет и повторно не проверяет.
- No `DELETE`; no `Idempotency-Key` requirement on create/update.
