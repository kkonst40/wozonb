# AGENTS.md - order-service

## Role

Owns the order lifecycle and is the entry point of the flow. Resolves products from
`product-service`, reserves stock, stores the order, publishes `OrderCreated`,
consumes `PaymentResult`, and exposes order reads. App port `8080`; Compose publishes `8080`; contract: `docs/contracts/orders.md`.

## HTTP API

Base path `/api/orders`; seller-scoped reads live under `/api/seller`; admin payment conflict queue under `/api/admin/payment-conflicts`.

- `POST /` - creates an order; requires `Idempotency-Key` (max 255 chars). New order
  → `201`, replay of the same key/payload → `200`; different payload with the same
  key → `409 idempotency_conflict`.
- `GET /{orderId}` - order with items; unknown id → `404 order_not_found`.
- `GET /?customerId=&status=&page=0&size=20` - paginated order summaries (without
  items) sorted `createdAt DESC`, tie-breaker `id ASC`; `customerId` and `status`
  (`PENDING|CONFIRMED|CANCELLED`) optional; `page >= 0`, `1 <= size <= 100`.
- `GET /api/seller/orders?sellerId=&status=&page=&size=`, `GET /api/seller/orders/{id}?sellerId=`
  and `GET /api/seller/revenue?sellerId=` - seller-scoped reads: only the seller's
  items/subtotal, `404 order_not_found` when no seller items, revenue by status and
  currency (CONFIRMED only counts as revenue).
- Errors are `ProblemDetail` + `code`: `validation_error` (400),
  `invalid_idempotency_key` (400), `idempotency_conflict` (409), `invalid_order` (422),
  `insufficient_stock` (422 + `items`), `inventory_reservation_conflict` (409),
  `catalog_unavailable` / `inventory_unavailable` (503, `Retry-After: 1`),
  `catalog_invalid_response` / `inventory_invalid_response` (502).

## Code map

- `api/` - `OrderController`, `SellerOrderController`, `PaymentConflictController`, mappers, DTOs, `OrderExceptionHandler`.
- `application/` - `OrderService` (idempotency/replay, catalog resolution, inventory
  reservation/release, order list), `SellerOrderService`, `OrderCreationTxService` (order + items + outbox in one transaction), `PaymentResultHandler`, `PaymentConflictService`, `OrderTimeoutScheduler`.
- `domain/` - `OrderEntity`, `OrderItemEntity` (with `sellerId`), `OrderStatus` (`PENDING`, `CONFIRMED`, `CANCELLED`).
- `outbox/` - outbox write, publisher, retry/dead-letter; `inbox/` - `processed_payment_events`, `payment_conflicts`.
- `catalog/` - `ProductCatalog` abstraction, HTTP and stub implementations; `inventory/` - `InventoryReservationClient`, HTTP/stub adapters and typed errors.
- `messaging/` - `PaymentResultListener` and contract records.

## Messaging

- On create, resolves products, generates `orderId`, reserves inventory via
  `POST /api/inventory/reservations`, then writes order + outbox; a failed reservation or
  unavailable inventory fails the request, and a failed order transaction triggers
  best-effort release. Reservation TTL is owned by `product-service`.
- Publishes `order-events` keyed by order id: `OrderCreated` is inserted into
  `outbox_events` in the order transaction and published by `OutboxPublisher`
  (poll 5s, retry 5s-5m, claim lease 1m with per-event claim token, dead-letter
  after 1h/50 attempts).
- Consumes `payment-results` (group `order-service`), keyed by order id; dedupes by
  `eventId` in `processed_payment_events`. Validates Kafka key = `orderId` and, if
  present, `customerId` = order customer. `SUCCEEDED` → `CONFIRMED`,
  `DECLINED`/`FAILED` → `CANCELLED` (only from `PENDING`); `TIMED_OUT` cancels
  `PENDING` with `PAYMENT_TIMEOUT` (final; terminal orders ignore timeout without
  conflict). Contradicting terminal results go to `payment_conflicts`, not applied; admin resolves them (`ACKNOWLEDGED`/`REFUND_CONFIRMED`, latter only for SUCCEEDED_AFTER_CANCELLED) without changing order/payment/stock.
- Permanent listener failures go to `payment-results.DLT`; invalid envelopes are not retried forever.

## Data

Migrations `V1`-`V12` create `orders`, `order_items`, `outbox_events` (claim token/lease `V11`),
`outbox_dead_letter`, `processed_payment_events`, `payment_conflicts` (`V12` adds `resolved_by`); `V10` adds nullable
`order_items.seller_id`; unique indexes enforce customer + idempotency key. Schema is Flyway-owned; add new migrations, never edit applied ones.

## Config

`application.yaml` has no datasource defaults: provide `SPRING_DATASOURCE_*` (Compose
does) or rely on the Compose dev-services integration. Key env vars:
`SPRING_KAFKA_BOOTSTRAP_SERVERS`, `ORDERS_KAFKA_TOPIC`, `PAYMENT_RESULTS_TOPIC`,
`PAYMENT_RESULTS_DLT_TOPIC`, `KAFKA_CONSUMER_GROUP_ID`, `OUTBOX_*`,
`ORDER_PENDING_ALERT_*`, `PRODUCT_CATALOG_MODE`, `PRODUCT_SERVICE_URL`,
`PRODUCT_CATALOG_ALLOW_STUB`, `PRODUCT_SERVICE_*_TIMEOUT`, `INVENTORY_MODE`,
`INVENTORY_SERVICE_URL`, `INVENTORY_ALLOW_STUB`, `INVENTORY_*_TIMEOUT`,
`OTEL_EXPORTER_OTLP_*`.

## Tests

`./mvnw test` (Windows `mvnw.cmd test`) runs unit and integration tests. Integration
tests import `TestcontainersConfiguration` with `postgres:18`, `apache/kafka-native:4.4.0`
and `grafana/otel-lgtm:0.41.2`; Docker is required. `application-test.yaml` switches
catalog and inventory to stubs; outbox-inspecting tests set `app.outbox.poll-interval=1h`.
Contract fixtures: `src/test/resources/contracts`. Seller reads are covered by
`SellerOrderControllerIntegrationTest` (multi-seller split, per-currency/status
revenue, legacy rows without `seller_id`) and unit tests (`SellerOrderServiceTest`,
`SellerOrderMapperTest`). Unit-only: `mvnw.cmd "-Dtest=OrderServiceTest,OrderRequestHasherTest,SellerOrderServiceTest,HttpInventoryReservationClientTest,InventoryConfigurationTest test"`.

## Gotchas

- `OrderTimeoutScheduler` only logs and emits `orders.pending.stale*` metrics for
  stale `PENDING` orders; it never cancels or changes them.
- Idempotency is scoped to `customerId` + key and compares a request hash on replay;
  a race on the unique index is recovered and returns the stored order.
- Catalog data is authoritative: names, prices and `sellerId` come from
  `product-service`, never from the client. `HttpProductCatalog` validates ids,
  duplicates, sellerId, price scale and currency in chunks of 100; order items
  snapshot `sellerId` (legacy rows with null `seller_id` are excluded from seller reads).
- Stock is reserved before the order transaction. If the order outcome is ambiguous,
  check whether the order exists before releasing; otherwise leave the reservation
  for the TTL sweeper. Do not move the reserve call inside the DB transaction.
- `insufficient_stock` is 422 with `items`; inventory unavailable is 503, not a
  partial order. List returns summaries without `items`; details are on `GET /{id}`.
