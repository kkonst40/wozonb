# AGENTS.md — product-service

## Role

Product catalog and inventory system of record. Stores products/stock in PostgreSQL
(`productdb`), validates seller existence in `seller-service` on create, exposes
HTTP/JSON, and consumes `payment-results` to confirm or release reservations.
`order-service` calls lookup/reservation endpoints synchronously. No user auth;
App port `8080`; Compose publishes it on host `8086`.

## HTTP API

Product catalog (`/api/products`):

- `GET /{id}` — product with `sellerId`, `availableQuantity`, `lowStock`, `lowStockThreshold`, `stockVersion`; includes inactive.
- `POST /lookup` — 1–200 ids for `order-service`; missing ids omitted.
- `GET /` - `page`, `size`, optional `active`, `sellerId`, `q` (case-insensitive substring over
  `name`/`sku`), `sort` (`createdAt|price|name`), `direction` (`asc|desc`, default `desc`), tie-breaker `id ASC`.
- `POST /` — requires `sellerId`; optional `initialQuantity` (default 0), `lowStockThreshold`;
  duplicate SKU → `409 duplicate_sku`. Verifies seller exists in `seller-service`: unknown →
  `404 seller_not_found`, directory failure → `503 seller_directory_unavailable` or `502 seller_directory_invalid_response`.
- `PUT /{id}` — full card replacement; `sku`/`sellerId` immutable; `version` required;
  `lowStockThreshold` may be null; seller existence is not rechecked.
- `DELETE /{id}` — soft delete (`active=false`), stock and reservations remain.

Stock (`/api/products/{id}/stock`):

- `GET` — `onHand`, `reserved`, `available`, `stockVersion`, `lowStock`.
- `PUT` — absolute stocktake; requires `stockVersion`; below `reserved` → `409`.
- `POST /adjustments` — delta with `type` (`RESTOCK/CORRECTION/RETURN/DAMAGE`) and
  `reason`; requires `Idempotency-Key`; replay returns stored result.

Reservations (`/api/inventory/reservations`):

- `POST` — `{orderId, items[]}`, all-or-nothing; `201` new / `200` replay.
- `GET /{orderId}`, `POST /{orderId}/confirm`, `POST /{orderId}/release` — idempotent.
- Statuses: `ACTIVE`, `CONFIRMED`, `RELEASED`, `EXPIRED`; TTL 30m, sweeper releases.

Errors are `ProblemDetail` plus `code`; details in `docs/contracts/product-catalog.md`
and `docs/contracts/inventory.md`.

## Code map

- `api/` — `ProductController`, `ProductStockController`, `InventoryController`, `ProductMapper`, `ProductExceptionHandler`, DTOs.
- `application/` — `ProductService`, `StockAdminService`, `InventoryReservationService`, `StockExpiryScheduler`, `PaymentResultInventoryHandler`, `InventoryMetrics`, commands/results/exceptions.
- `domain/` — product, stock, reservation, movement, adjustment, conflict entities.
- `repository/` — Spring Data repositories; stock mutations use pessimistic locks ordered by product id.
- `seller/` — `SellerDirectoryClient`, HTTP/stub clients, configuration, typed seller errors.
- `messaging/` — `PaymentResultInventoryListener`, contract record, DLT config.

## Messaging

- Consumes `payment-results` (group `product-service-inventory`, `auto-offset-reset=latest`),
  dedupes by `eventId` in `processed_payment_events`. `SUCCEEDED` confirms `ACTIVE`;
  after `EXPIRED` tries late confirmation, otherwise records `inventory_conflicts`.
  `DECLINED`/`FAILED`/`TIMED_OUT` releases; `RELEASED` + success is a conflict.
- Permanent failures go to `payment-results.inventory.DLT`; business conflicts stay in `inventory_conflicts`.

## Data

Flyway `V1` creates `products`; `V2` adds immutable `seller_id`; `V3` creates
`product_stock`, reservations/items, movements, adjustments, inbox and conflicts.
Production migrations contain no demo seed data; integration tests load
`src/test/resources/db/testdata/V4__seed_test_data.sql` via test-profile Flyway locations
(`COFFEE`/`TEA`/`TRAVEL-MUG`, stock 1_000_000). Schema is Flyway-owned; add new migrations
instead of editing applied ones.

## Config

Defaults: `SPRING_DATASOURCE_URL`, `KAFKA_BOOTSTRAP_SERVERS`, `PAYMENT_RESULTS_TOPIC`,
`PAYMENT_RESULTS_INVENTORY_DLT_TOPIC`, `KAFKA_CONSUMER_GROUP_ID`, `SELLER_DIRECTORY_MODE=http`,
`SELLER_DIRECTORY_ALLOW_STUB=false`, `SELLER_SERVICE_URL=http://localhost:8089`,
`SELLER_SERVICE_TOKEN=local-dev-token`, `SELLER_SERVICE_CONNECT_TIMEOUT=2s`,
`SELLER_SERVICE_REQUEST_TIMEOUT=4s`, `INVENTORY_RESERVATION_TTL=30m`, `INVENTORY_EXPIRY_*`,
`server.port=8080`. Actuator exposes `health,info,prometheus`.

## Tests

`./mvnw test` (Windows `mvnw.cmd test`). Integration tests use `@ActiveProfiles("test")`
+ `@Import(TestcontainersConfiguration.class)` with `postgres:18`, `apache/kafka-native:4.4.0`,
`grafana/otel-lgtm:0.41.2`; `application-test.yaml` enables the seller-directory stub
(accepts any non-null sellerId). Tests share a DB seeded from `db/testdata`; use unique
SKUs/order ids and avoid absolute totals. Unit-only: `mvnw.cmd -Dtest=ProductServiceTest,HttpSellerDirectoryClientTest,ProductMapperTest,ProductExceptionHandlerTest test`.

## Gotchas

- SKU is globally unique; `sellerId` is validated against `seller-service` only on
  `POST` (HTTP client with service Bearer token) and immutable afterwards; test
  fixtures seed matching seller ids and real runtime never uses the stub.
- `POST` checks duplicate SKU and local fields before calling `seller-service`; an
  unknown seller creates neither product nor stock/movement rows.
- `PUT` product is full replacement: `active`, `version` and all card fields are
  mandatory; only `description` and `lowStockThreshold` are nullable.
- Catalog list uses a JPA `Specification` for combined filters; invalid `sort`,
  `direction` or `q` > 100 chars -> `400 validation_error`. `q` escapes `%`/`_`.
- `PUT` stock (versioned absolute set) and `POST` adjustments (idempotent delta) differ.
- Reservations are per product, not per order line; duplicate ids are aggregated.
  `available = onHand - reserved`. Expiry is a cleanup threshold: `ACTIVE` can be
  confirmed after `expiresAt` until the sweeper runs; late `SUCCEEDED` after
  `RELEASED` is a conflict.
- Conflicts have no admin resolution API; use DB/metrics. Uncaught
  `DataIntegrityViolationException` is a 500, not `duplicate_sku`.
