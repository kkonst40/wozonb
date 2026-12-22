# AGENTS.md — payment-service

## Role

Consumes `OrderCreated`, validates the saved payment method and mandate, charges the
mock PSP, runs retry/reconciliation, and publishes `PaymentResult`. Owns saved payment
methods and the manual reconciliation queue. App port `8080`; Compose publishes `8081`.

## HTTP API

- `POST /api/payment-methods` — binds a PSP token; requires `Idempotency-Key`; `201`
  with `ACTIVE` or `PENDING_3DS` + `nextAction`; `binding_error`/`duplicate` on 409.
- `POST /api/payment-methods/{id}/confirm?customerId=...` — confirms 3DS with
  `challengeId`; idempotent.
- `GET /api/payment-methods?customerId=...` and `GET /api/payment-methods/{id}?customerId=...`
  - masked method + mandate, `isDefault`, `createdAt`, `revokedAt`; never the PSP token.
- `POST /api/payment-methods/{id}/default?customerId=...` - make an `ACTIVE` method
  default (clears previous default in one transaction); non-active -> `409
  payment_method_state_conflict`.
- `DELETE /api/payment-methods/{id}?customerId=...` - local revoke (`REVOKED` +
  revoked mandate, idempotent `204`); a revoked default is reassigned to another
  `ACTIVE` method (earliest `created_at`, `id`) if one exists.
- `GET /api/payments/{paymentId}`, `GET /api/payments/by-order/{orderId}`,
  `GET /api/payments?customerId=&status=&page=&size=` - read API for payment status
  (masked card metadata, errors/attempts, timestamps; never PSP tokens). Unknown
  payment/order -> `404 not_found`. Contract: `docs/contracts/payments.md`.
- `GET /api/admin/payments/manual-reconciliation?limit=` - queue (default 50, 1-200);
  `POST /api/admin/payments/{paymentId}/manual-reconciliation` — body
  `{mode, operator, note}`, modes `LOOKUP_ONLY`, `RECONCILE` (default),
  `LOOKUP_AND_RETRY`, only for `MANUAL_RECONCILIATION_REQUIRED`, else 409.
  Both require any `Authorization: Bearer ...` header (local check only).
- Errors use `{"error": "code", "message": "..."}`: `not_found`, `binding_error`,
  `payment_method_state_conflict`, `manual_reconciliation_conflict`, `unauthorized`,
  `duplicate`, `gateway_rejected`, `gateway_unavailable`, `invalid_request`.

## Code map

- `api/` — `PaymentMethodController`, `AdminPaymentController`, exception handler, DTOs.
- `application/` — `OrderCreatedHandler` (inbox + pending payment),
  `PaymentProcessingService` (claims/charge/retry/outbox), `PaymentRetryWorker`,
  `PaymentReconciliationWorker`, `PaymentRecoveryService`,
  `ManualPaymentReconciliationService`, factories and retry policies.
- `gateway/` — port, HTTP/stub adapters, typed errors; `domain/` — statuses, attempts,
  mandates, `RetryPolicy`; `inbox/`, `outbox/` — dedupe and `payment_result_outbox`.

## Statuses and processing

`PENDING` → `PROCESSING` → `SUCCEEDED`/`DECLINED`/`FAILED`; ambiguous outcomes go to
`RECONCILIATION_REQUIRED`/`RECONCILING`, then `MANUAL_RECONCILIATION_REQUIRED`:
automatic exhaustion emits one `PaymentTimedOut`/`TIMED_OUT` (outbox keeps one event
per `payment_id`), manual resolution updates only payment status, and
`LOOKUP_AND_RETRY` is rejected after timeout. Never publish `FAILED` on timeout/5xx;
retries reuse `payment:<orderEventId>`, from attempt 2 lookup first; only `NOT_FOUND`
allows pre-charge validation and a new charge. Claimed work carries `claim_token`;
stale workers cannot update. Scheduler pool has 3 threads.

## Messaging

- Consumes `order-events` (group `payment-service`), validates the envelope/key, and
  dedupes by `eventId` in `inbox_events`; DLT: `order-events.payment.DLT`.
- Publishes `payment-results` keyed by order id through `payment_result_outbox`
  (claim/lease, default poll 1s); consumers dedupe by `eventId`.

## Data

Flyway `V1`–`V10` create `payments` (claim token `V10`), `inbox_events`,
`payment_result_outbox` (unique `payment_id`), `payment_methods`, `payment_mandates`,
retry/deadline columns/indexes. Amounts use `BigDecimal`; only tokens/masked metadata
are stored; schema is Flyway-owned and changes require new migrations.

## Config

`application.yaml` has no datasource defaults: provide `SPRING_DATASOURCE_*` or use
Compose. Key env vars: `SPRING_KAFKA_BOOTSTRAP_SERVERS`, `ORDERS_KAFKA_TOPIC`,
`ORDERS_KAFKA_DLT_TOPIC`, `PAYMENT_RESULTS_TOPIC`, `KAFKA_CONSUMER_GROUP`,
`PAYMENT_GATEWAY_MODE` (`http`/`stub`), `PAYMENT_GATEWAY_URL/TOKEN`,
`PAYMENT_RETRY_*`, `PAYMENT_RECONCILIATION_*`, `PAYMENT_RESULTS_*`, `PAYMENT_SCHEDULER_POOL_SIZE`, `OTEL_EXPORTER_OTLP_*`.

## Tests

`./mvnw test` (Windows `mvnw.cmd test`). Integration tests use
`TestcontainersConfiguration` (`postgres:18`, `apache/kafka-native:4.4.0`,
`grafana/otel-lgtm:0.41.2`); Docker is required. `application-test.yaml` selects the
stub gateway and accelerates retry/outbox intervals (50–200 ms, lease 1s); contract
fixtures are in `src/test/resources/contracts`. Unit-only:
`mvnw.cmd -Dtest=PaymentProcessingServiceTest,RetryPolicyTest,HttpPaymentGatewayTest test`.

## Gotchas

- Admin auth checks only the `Bearer ` prefix, not the token value; local demo only.
- Supported mandate is `UNSCHEDULED`; `RECURRING`/`INSTALLMENT` are rejected. One
  default `ACTIVE` card per customer; mock PSP has no revoke endpoint, so card
  revocation is local. Per-customer payment-method mutations take a transaction
  advisory lock (`pg_advisory_xact_lock` keyed by `customer_id`), and conditional
  default transitions check affected rows so concurrent bind/confirm/default/revoke
  keep the invariant. Expired cards (`expMonth`/`expYear`, UTC) are rejected at
  bind/confirm and before charge; PSP also returns `400 card_expired`. HTTP 401/403/
  404/405/3xx on charge are transient (retry/reconciliation), business 4xx permanent.
  There is no capture/refund API; `PaymentTimedOut` cases are resolved manually with
  lookup/reconcile and external refund. Metrics labels are fixed enums; see `docs/observability.md`.
