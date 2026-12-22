# AGENTS.md — notification-service

## Role

Consumes order/payment events, resolves recipients via the customer directory, stores
and dispatches notifications, and publishes delivery-status events. App `8080`,
Compose `8083`.

## HTTP API (`/api/notifications`)

Contract: `docs/contracts/notifications.md`.

- `GET /?customerId=&orderId=&type=&status=&unread=&page=&size=` — paginated list
  (`{items,page,size,totalElements,totalPages}`, `createdAt DESC`), `size` 1–100;
  each item includes `readAt`.
- `GET /{notificationId}` — single notification; unknown id → `404` with plain
  `ProblemDetail` (no `code` field, unlike order/product).
- `POST /{notificationId}/read?customerId=<uuid>` — mark read only if owned by that
  customer (idempotent, returns updated notification); foreign/unknown → `404`.
- `POST /read-all?customerId=<uuid>` — mark all unread for customer, returns
  `{"updated": n}`.
- Notifications are created/processed only through Kafka handlers; the REST API is
  read/read-state only.

## Code map

- `api/` — `NotificationController`, `NotificationMapper`, exception handler, DTO.
- `application/` — `OrderCreatedHandler`, `PaymentResultHandler`,
  `NotificationFactory`/`EventFactory`, processing and dispatch services, query service.
- `domain/` — `Notification`, `NotificationAttempt`, `NotificationStatus`
  (`PENDING`, `PROCESSING`, `ACCEPTED`, `SENT`, `FAILED`), type/channel enums.
- `gateway/` and `customer/` — ports, HTTP/stub adapters, typed exceptions.
- `inbox/`, `outbox/` — dedupe and `notification_outbox`.

## Flow and statuses

`PENDING` → `PROCESSING` → `ACCEPTED` or `SENT`; permanent rejection, exhausted
retries or an expired lease → `FAILED`. `ACCEPTED` means the provider queued the
message, **not** delivered. `SENT` requires explicit delivery confirmation and is
currently not produced by the mock provider. Workers claim due rows with a lease
(`attempt_count` is the fencing token on every status transition), renew/check the
lease before each provider send (refreshing remaining batch rows as well), skip
rows whose claim was lost, and only enqueue `NotificationAccepted` /
`NotificationSent` / `NotificationFailed` when the fenced status update affected
the row.

## Messaging

- Consumes `order-events` and `payment-results` (group `notification-service`),
  dedupes by `eventId` in `inbox_events`. `inbox_events` insert happens first in the
  same transaction as notification creation; only a new event calls the customer
  directory. Duplicate delivery performs no external lookup, and a failed lookup
  rolls back the inbox insert so redelivery can retry.
- `OrderCreated` also upserts `order_recipients`; a `PaymentResult` without
  `customerId` falls back to that projection. Missing recipient is transient:
  processing fails and Kafka retries.
- DLTs: `order-events.notification.DLT`, `payment-results.notification.DLT`
  (permanent/deserialization errors only; already-processed duplicates are acked).
- Publishes `notification-events` keyed by order id via `notification_outbox`
  (poll 1s); no consumers yet. Contract: `docs/contracts/notification-events.md`.

## Data

Flyway `V1`/`V2` create `inbox_events`, `order_recipients`, `notifications`,
`notification_outbox`; `V3` adds `read_at`, `V4` allows `PAYMENT_TIMED_OUT`.
Schema is Flyway-owned. `notifications.attempt_count` doubles as the claim fencing token (no extra migration).

## Config

`application.yaml` has no datasource defaults: provide `SPRING_DATASOURCE_*` or use
Compose. Key env vars: `SPRING_KAFKA_BOOTSTRAP_SERVERS`, `ORDERS_KAFKA_TOPIC`,
`PAYMENT_RESULTS_TOPIC`, `NOTIFICATION_EVENTS_TOPIC`, `KAFKA_CONSUMER_GROUP`,
`NOTIFICATION_GATEWAY_MODE` (`http`/`stub`), `NOTIFICATION_GATEWAY_URL/TOKEN`,
`CUSTOMER_SERVICE_MODE/URL/TOKEN`, `NOTIFICATION_RETRY_*`,
`NOTIFICATION_OUTBOX_*`, `NOTIFICATION_FROM_ADDRESS`, `OTEL_EXPORTER_OTLP_*`.

## Tests

`./mvnw test` (Windows `mvnw.cmd test`). Integration tests use
`TestcontainersConfiguration` with `postgres:18`, `apache/kafka-native:4.4.0` and
`grafana/otel-lgtm:0.41.2`; Docker is required. `application-test.yaml` uses the
stub gateway and stub customer directory (`allow-synthetic: true`) and accelerates
retry/outbox intervals (50–200 ms, lease 1s). Contract fixtures live in
`src/test/resources/contracts`. Unit-only:
`mvnw.cmd -Dtest=NotificationProcessingServiceTest,RetryPolicyTest,HttpNotificationGatewayTest test`.

## Gotchas

- The stub customer directory refuses to start unless `app.customer.allow-synthetic=true`
  (test/local only). In Compose the Java `customer-service` stores profiles in
  PostgreSQL and returns `404` for unknown UUIDs; clients must create a customer
  before binding a payment method.
- Only `EMAIL` channel and types `ORDER_CREATED`, `PAYMENT_SUCCEEDED`,
  `PAYMENT_FAILED`, `PAYMENT_TIMED_OUT` exist. Recipient is resolved once at notification creation.
- `ACCEPTED` is not delivery: do not treat it as `SENT` or change status semantics
  without updating the contract and dashboards.
- `GET /api/notifications` returns a page object (not a flat array), including when
  only `orderId` is supplied; callers read `page.items`. `readAt` is an independent
  in-app read marker and does not change delivery `status`.
