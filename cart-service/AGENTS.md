# AGENTS.md - cart-service

## Role

Server-side customer shopping cart system of record. Stores only `customerId`,
`productId`, quantity and cart currency in PostgreSQL (`cartdb`); prices, names,
availability and currency checks are done live by BFF through `product-service`.
Authenticated customers only (BFF derives `customerId` from the session cookie);
no anonymous server cart. No Kafka/outbox, no admin endpoints. App port `8080`;
Compose publishes host `8088`. Contract: `docs/contracts/cart-service.md`.

## HTTP API

Base `/v1/customers/{customerId}/cart`; every endpoint requires
`Authorization: Bearer local-dev-token` (`CART_SERVICE_TOKEN`). `GET /healthz`
and `/actuator/**` are open.

- `GET /` - raw cart; absent cart (or cart with no item rows) is canonically empty
  `{customerId, currency: null, items: [], totalQuantity: 0, updatedAt: null}`;
  read as one consistent snapshot.
- `POST /items {productId, quantity, currency}` - add quantity (creates line).
- `PUT /items/{productId} {quantity, currency}` - set exact quantity (upsert);
  unchanged quantity is a no-op (no `updated_at`/TTL/metric change).
- `DELETE /items/{productId}` - idempotent remove; deleting the last line removes
  the cart row.
- `DELETE /` - idempotent clear.
- `POST /merge {currency, items:[{productId, quantity}]}` - idempotent login merge,
  keeps `max(existing, incoming)` per product; duplicates collapse by max;
  `items` must be non-empty (1..100 entries); merge that raises no line is a no-op
  (no `updated_at`/TTL/metric change).
- All mutations return `200` with the raw cart. Limits: quantity `1..999` per line,
  max `100` distinct products per cart, single currency per cart; first write fixes
  currency, mismatches fail `409 cart_currency_conflict`.

Errors are `ProblemDetail + code`: `400 validation_error`,
`401 unauthorized`, `409 cart_currency_conflict`, `409 cart_quantity_exceeded`,
`409 cart_item_limit_exceeded`.

## Code map

- `api/` - `CartController`, `CartMapper`, `CartExceptionHandler`, DTOs,
  `HealthController`.
- `application/` - `CartService`, commands/results, exceptions, `CartMetrics`,
  `CartCleanupScheduler`.
- `repository/` - `CartRepository` (JDBC `JdbcTemplate`, row locks via
  `SELECT ... FOR UPDATE`).
- `config/` - `CartAuthInterceptor` + `CartWebConfiguration` for `/v1/**`.

## Data

Flyway `V1__create_cart_tables.sql` creates `carts` (PK `customer_id`, `currency`
`CHAR(3)`, timestamps) and `cart_items` (PK `(customer_id, product_id)`, quantity
check `1..999`, FK cascade) plus `carts_updated_at_idx`. Empty carts are not
stored; removing the last line or clearing deletes the `carts` row. Never edit an
applied migration.

## Config

`SPRING_DATASOURCE_URL/USERNAME/PASSWORD` (defaults point to local `cartdb`),
`CART_SERVICE_TOKEN`, `CART_TTL` (`30d`), `CART_CLEANUP_ENABLED` (`true`),
`CART_CLEANUP_INTERVAL` (`1h`), `CART_CLEANUP_BATCH_SIZE` (`200`, `1..1000`),
`OTEL_EXPORTER_OTLP_*`. `CartCleanupScheduler` deletes expired carts in batches
using `updated_at`; candidates are locked with `FOR UPDATE SKIP LOCKED` and the
`DELETE` rechecks `updated_at < cutoff`, so concurrently updated carts survive.
Metric `carts.expired` (Prometheus `carts_expired_total`). Mutation counter
`carts.items.changed{action}` (Prometheus
`carts_items_changed_total{action=add|set|remove|clear|merge}`) increments only
on actual changes.

## Tests

`./mvnw test` (Windows `mvnw.cmd test`). Integration tests use
`TestcontainersConfiguration` with `postgres:18` and `grafana/otel-lgtm:0.41.2`;
Docker is required. Unit-only:
`mvnw.cmd -Dtest=CartServiceTest,CartCleanupSchedulerTest,CartMapperTest,CartExceptionHandlerTest,CartAuthInterceptorTest test`.
Contract fixtures: `src/test/resources/contracts/cart-response.json`,
`cart-empty-response.json`. Coverage: auth on all endpoints, lifecycle, customer
isolation, max-merge and no-op set/merge idempotency (timestamps + metrics),
validation/domain conflicts and `ProblemDetail` format, item limit for add/set/merge,
concurrent adds to the same product, concurrent cleanup vs. cart update, canonical
empty/snapshot reads, expired-cart cleanup and `carts.expired` metric, scheduler
batching/config validation, mutation metrics only on actual changes, `/healthz` and
Actuator Prometheus metrics.

## Gotchas

- `cart-service` never calls `product-service` and never stores product names,
  prices or availability; BFF validates products and enriches responses.
- BFF clears the server cart best-effort after new order creation (`201` from
  `POST /api/orders`); idempotent replay (`200`) does not clear it; cart-service knows
  nothing about orders.
- `POST /merge` is idempotent by `max` semantics, not additive, so retries after
  network errors cannot double quantities.
- All mutations lock or create the cart row first (`ON CONFLICT DO NOTHING` +
  `FOR UPDATE`), so concurrent writes for one customer are serialized.
- `DELETE /items/{productId}` on an unknown/missing cart still returns the empty
  cart with `200`.
