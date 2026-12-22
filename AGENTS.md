# AGENTS.md

## Repository

Event-driven order/payment demo: Angular 22 frontend, nine standalone Spring Boot 4.2 /
Java 25 services, two Go mocks, MinIO media, Kafka, PostgreSQL per service, Prometheus/Grafana.

| Component | Host port | Notes |
| --- | --- | --- |
| `frontend` | 5173 | Angular 22 + Vite; nginx container proxies `/api` to BFF, PSP popup |
| `order-service` | 8080 | REST API, order lifecycle, catalog client, seller-scoped order/revenue reads |
| `payment-service` | 8081 | Payment methods, gateway charges, reconciliation, payment reads |
| `payment-gateway` | 8082 | Go mock PSP + hosted card/3DS page (`/hosted`) |
| `notification-service` | 8083 | Email notification pipeline, read/unread inbox API |
| `notification-provider` | 8084 | Go mock email provider |
| `customer-service` | 8085 | Java customer directory (PostgreSQL) |
| `product-service` | 8086 | Catalog + inventory; validates seller on create, reserves stock, consumes `payment-results` |
| `bff` | 8087 | Stateless frontend-facing API: sessions, CORS, aggregation, media gateway |
| `cart-service` | 8088 | Server-side customer cart (PostgreSQL, TTL cleanup) |
| `seller-service` | 8089 | Seller directory (PostgreSQL; BFF admin + seller cabinet login/profile) |
| `media-service` | 8090 | Media metadata/variants (PostgreSQL) + files in MinIO; internal-only API |
| MinIO | internal :9000 | Private bucket `media` for originals and variants (no host port) |
| Kafka / Prometheus / Grafana | 9092 / 9090 / 3000 | `order-postgres` is also exposed on 5432 |

Flow: `frontend` → `/api` → `bff` → services; `order-service` → `product-service`
(lookup + stock reservation); `product-service` → `seller-service` (seller existence on product create); `order-service` → `order-events` → {`payment-service`,
`notification-service`}; `payment-service` → `payment-results` → {`order-service`,
`notification-service`, `product-service`}; `notification-service` → `customer-service`
(sync recipient lookup); browser opens the Go PSP hosted page (`payment-gateway
/hosted`) for card tokenization/3DS and sends only the token to `bff`; `bff` reads
`customer-service`, `cart-service`, `seller-service` (admin, seller login/profile, product seller checks) and
seller-scoped `order-service` reads with service tokens, validates/enriches the server
cart from `product-service`, and clears it best-effort only on new order (`201`).
`bff` calls `media-service` for product images/banners and seller/customer avatars/logos,
serves `/api/media/{id}/{variant}`, fails open on media reads; `media-service` uses MinIO + PostgreSQL.
Orders snapshot `sellerId` per line and expose seller-only items/revenue; conflicting terminal payment results go to `payment_conflicts` and are resolved via admin audit only (`ACKNOWLEDGED`/`REFUND_CONFIRMED`, terminal order status immutable); `notification-service` → `notification-events` (no consumers yet);
`cart-service` and `media-service` have no Kafka.

## Build, run, verify

Each Java service is an independent Maven project with its own wrapper (no root aggregator POM); run commands inside the service directory, Windows `mvnw.cmd`.

- Test one service: `./mvnw test` (unit + Testcontainers; Docker required except `bff` HTTP stubs).
  `./mvnw clean package` builds; tests run per service (Go mocks: `go test ./...`).
- Frontend: container `make up` (nginx on `5173`, `/api` → `bff:8080`);
  local dev `cd frontend && npm install && npm start` (Node >=24.15, Vite `5173` via
  proxy), `npm run build`, `npm test -- --watch=false`; see `frontend/AGENTS.md`; targets: `frontend-install`, `frontend-build`.
- Full stack: `make up` / `docker compose up -d --build`; stop: `make down`; logs:
  `make logs`; realistic demo data (password `qwerty`, 80 sellers / 200 customers / 340 products):
  `pwsh ./scripts/seed-demo-data.ps1` or `bash ./scripts/seed-demo-data.sh`.
- CI: `.github/workflows/ci.yml` — Java matrix (`mvnw test`), frontend (`npm ci`,
  tests, build), Go mocks (`go test`, `go vet`), Compose/Prometheus/Grafana checks.
- Go mocks: `go test ./...` inside each `external-services/*` directory.

## Cross-cutting rules

- Kafka delivery is at-least-once: producers use transactional outbox, consumers
  deduplicate by `eventId` (inbox), permanent failures go to the documented DLT.
  Keep these patterns; do not publish directly from request/consumer transactions.
- Wire contracts live in `docs/contracts/*.md` and are the source of truth; update contract, producer/consumer DTOs and `src/test/resources/contracts` fixtures when payloads change.
- Do not unify error formats: `order-service`, `product-service`, `customer-service`,
  `seller-service`, `cart-service`, `media-service` use `ProblemDetail + code`;
  `payment-service` returns `{"error","message"}`; `notification-service` plain `ProblemDetail`.
  `bff` exposes unified `ProblemDetail + code` (`docs/contracts/bff.md`) and maps upstream errors.
- Schema is owned by Flyway (`src/main/resources/db/migration`); never edit an applied migration, add the next `V<n>__*.sql` (no Hibernate DDL).
- Order creation, payment-method binding, card binding through BFF and stock
  `adjustments` require `Idempotency-Key`; product/seller/customer writes and stock `PUT`
  do not. Card data is entered only on the PSP hosted page; never add PAN/CVV to Java or
  Angular DTOs/forms or logs. Kafka consumers/workers use leases/claims; preserve
  transaction boundaries.
- Inventory is owned by `product-service`: `onHand + reserved`, reservations keyed by
  `orderId`, TTL 30m, and `payment-results` drives confirm/release. `order-service`
  fails closed when reservation is unavailable. Details: `docs/contracts/inventory.md`.
- Media is owned by `media-service` + MinIO (`docs/contracts/media.md`): JPEG/PNG/WebP max
  5 MB; product/banners max 10 with order/primary; seller logo/customer avatar replace;
  variants `original/large(1920)/medium(800)/thumb(256)`; BFF checks roles/ownership/proxies; MinIO private.
- `bff` is stateless (no DB, no Kafka): customer/seller password auth uses Spring Security
  JWT access (memory/Bearer) + rotating refresh JWT in HttpOnly cookie; BCrypt hashes and
  refresh sessions live in customer/seller services, BFF checks session state per request.
  Admin stays `BFF_ADMIN_TOKEN` + `bff_admin_session` cookie. BFF hides service tokens,
  derives ids only from verified JWT, never accepts raw PAN/CVV (tokenized on Go PSP hosted
  page, only `providerPaymentMethodId` sent), sanitizes customer/seller views (admin sees
  full fields). Cart lives in `cart-service`; BFF proxies `/api/cart/**` with JWT
  `customerId` and live product enrichment; guests store productId/quantity and refresh via
  public `POST /api/products/lookup`; cart clears best-effort only on new order (`201`).
  Seller ownership/scoping: `docs/contracts/bff.md`.
- Frontend (`frontend/AGENTS.md`): Angular 22 standalone/signals/zoneless + Vitest, lazy
  pages, Bearer+refresh interceptor, guest cart + BFF server cart for signed-in customers
  (merged on login), PSP popup via `postMessage`. Buyer `/account` tabs (overview, profile +
  password change, orders, wallet, notifications); seller `/seller` login, overview/revenue,
  products/stock, orders, profile + password change. Admin sections use real APIs (overview,
  products/stock, orders/detail, payments + manual reconciliation, notifications, customers/sellers, banners). UI copy user-facing only (no notes/IDs); config `window.__APP_CONFIG__`.
- Metrics: business prefixes `orders_`, `payments_`, `notifications_`, `products_`,
  `customers_`, `sellers_`, `carts_`, `bff_`, `media_`; never put IDs, URIs or exception
  text in labels. Details: `docs/observability.md`.
- Internal service auth is the mock Bearer `local-dev-token` (`customer-service`,
  `seller-service`, `cart-service`, `media-service` check the token value; payment admin
  checks only the scheme). Browser auth is BCrypt passwords + JWT/refresh cookies (demo
  password `qwerty`); admin uses `BFF_ADMIN_TOKEN`. Never commit secrets.
- Keep `AGENTS.md` files current and lean: read/update them when code, config, contracts or
  tests change; root 40–100 lines, service 30–100; beyond ~200 lines move content to `docs/`.
