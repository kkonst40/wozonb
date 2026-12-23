# AGENTS.md — customer-service

## Role

Customer directory system of record. Stores customers in PostgreSQL (`customerdb`) and
serves the synchronous recipient lookup used by `notification-service`. App port `8080`;
Compose publishes it on host `8085`. No Kafka, no outbox. Contract:
`docs/contracts/customer-service.md`.

## HTTP API

Base path `/v1/customers`; every endpoint requires
`Authorization: Bearer local-dev-token` (`CUSTOMER_SERVICE_TOKEN`).

- `POST /` — creates a customer from `{email, name?, password}`; `201` + `Location`;
  password policy (not blank, ≥6 Java chars, ≤72 UTF-8 bytes, never trimmed) violation →
  `400 validation_error`; duplicate email → `409 duplicate_email`.
- `POST /authenticate` — `{email,password}` → `200` flat profile + `authVersion`;
  unknown email/wrong password → identical `401 invalid_credentials` (dummy BCrypt check
  for unknown email).
- `PUT /{customerId}/password` — `{currentPassword,newPassword}` → `204`; wrong current →
  `400 invalid_current_password`; unknown customer → `404 customer_not_found`; bumps
  `authVersion`, updates `updatedAt`, revokes all customer sessions.
- `POST /auth-sessions` — `{customerId,sessionId,tokenId,authVersion,expiresAt}` → `204`;
  unknown customer `404 customer_not_found`, version mismatch `401 invalid_credentials`,
  non-future expiry `400 validation_error`.
- `POST /auth-sessions/rotate` — `{customerId,sessionId,oldTokenId,newTokenId,authVersion,newExpiresAt}`
  → `200 CustomerAuthResponse`. Missing/expired/mismatched token → `401 invalid_refresh_token`;
  replay revokes the session family on 401; customer missing or version mismatch revokes all
  customer sessions on 401; success marks old row revoked and inserts new row in one locked
  transaction.
- `POST /auth-sessions/revoke` — `{customerId,sessionId}` → `204`; idempotently revokes all
  rows of that customer/session family.
- `POST /auth-state` — `{customerId,sessionId,authVersion}` → `200 {"active": boolean}`;
  false for unknown/expired/revoked/version-mismatched states (never 404).
- `GET /{customerId}` — full profile; unknown UUID → `404 customer_not_found`.
- `GET /by-email?email=...` — normalized email lookup for BFF demo login; unknown →
  `404 customer_not_found`, invalid → `400 validation_error`.
- `GET /?page=0&size=20` — paginated list sorted by `createdAt DESC`; `size` 1–100.
- `PUT /{customerId}` — full replacement of `email`/`name`; does not change password or
  `authVersion`; same conflicts as create.
- `GET /healthz` — compatibility health used by Compose; actuator exposes
  `health,info,prometheus`.

`CustomerResponse` exposes `customerId`, `email`, `name`, `createdAt`, `updatedAt`;
`CustomerAuthResponse` adds `authVersion`. Neither exposes `passwordHash`. Errors are
`ProblemDetail` plus `code`: `validation_error`, `unauthorized`, `customer_not_found`,
`duplicate_email`, `invalid_credentials`, `invalid_refresh_token`,
`invalid_current_password`. There is no delete endpoint.

## Code map

- `api/` — `CustomerController`, `CustomerMapper`, `CustomerExceptionHandler`, DTOs,
  `HealthController`.
- `application/` — `CustomerService`, commands/results, auth exceptions, `CustomerMetrics`.
- `domain/` — `CustomerEntity`, `CustomerRefreshSessionEntity`; `repository/` — Spring Data
  repositories.
- `config/` — Bearer interceptor, MVC registration, `AuthConfiguration` (BCrypt encoder).

## Data

Flyway `V1` creates `customers` (`password_hash`, `auth_version` default 0) and
`customer_refresh_sessions` (`token_id` PK, `session_id`, `customer_id` FK cascade,
`auth_version`, `expires_at`, `created_at`, `revoked_at`, indexes on customer/session/expiry).
Production migrations contain no demo seed data; integration tests load
`src/test/resources/db/testdata/V2__seed_test_data.sql` via test-profile Flyway
locations (`3333...`/`4444...`, password `qwerty`).

## Config

`SPRING_DATASOURCE_URL/USERNAME/PASSWORD` (defaults point to local `customerdb`),
`CUSTOMER_SERVICE_TOKEN` (default `local-dev-token`), `AUTH_BCRYPT_STRENGTH`
(`app.auth.bcrypt-strength`, default `12`), `OTEL_EXPORTER_OTLP_*`, `server.port=8080`.
Actuator exposes `health,info,prometheus`.

## Tests

`./mvnw test` (Windows `mvnw.cmd test`). Integration tests use
`TestcontainersConfiguration` with `postgres:18` and `grafana/otel-lgtm:0.41.2`;
Docker is required. `application-test.yaml` sets BCrypt strength 4. Unit-only:
`mvnw.cmd -Dtest=CustomerServiceTest,CustomerAuthServiceTest,CustomerExceptionHandlerTest test`.
Contract fixture: `src/test/resources/contracts/customer-response.json`.

## Gotchas

- There is no auto-provision: unknown customers return `404`. Callers must create a
  customer before using its `customerId`.
- Email is trimmed and lowercased before validation/uniqueness; length limits
  (`email` 320, `name` 200) apply after trim. Email grammar: ASCII local part (1–64,
  dot-separated atoms, allowed ``!#$%&'*+/=?^_`{|}~-``), dot-separated domain labels (1–63,
  no edge hyphen, domain ≤255) with alphabetic TLD 2–63; `name` blank becomes `null`.
- Passwords are never trimmed; policy is non-blank, ≥6 Java chars, ≤72 UTF-8 bytes.
  Unknown-email authentication still performs a dummy BCrypt check.
- Rotation uses a pessimistic lock (`findByTokenIdForUpdate`) and
  `@Transactional(noRollbackFor = InvalidRefreshTokenException.class)` so replay and
  version-mismatch revocations persist despite the 401 response. `auth-state` never throws
  404; it returns `active=false`.
- `notification-service` reads only `customerId` and `email`; extra response fields
  and `ProblemDetail` errors do not require changes there.
- No `DELETE`; no `Idempotency-Key` requirement on create or auth endpoints.
