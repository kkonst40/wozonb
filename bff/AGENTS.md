# AGENTS.md - bff

## Role
Stateless frontend-facing backend for the demo (no DB, Flyway, Kafka, outbox). Owns `/api/**`:
Spring Security JWT access/refresh auth, admin HMAC cookie, CORS, token hiding, error
normalization, safe views, order aggregation, cart/wallet/seller/media proxy+enrichment
(MinIO stays private behind `media-service`). PAN/CVV never enters BFF; port `8080`,
Compose publishes `8087`; contract `docs/contracts/bff.md`.

## HTTP API
Public:
- `POST /api/auth/register|login|refresh|logout`, `GET/PUT /api/me`, `PUT /api/me/password` -
  customer auth: access JWT in body (`Authorization: Bearer`), refresh JWT in HttpOnly
  `bff_refresh_token` cookie (`Path=/api/auth`, rotated); hashes/sessions in `customer-service`;
  `POST/DELETE /api/me/avatar` require customer JWT.
- `POST /api/seller/auth/login|refresh|logout`, `GET/PUT /api/seller/me`, `PUT /api/seller/me/password`,
  `POST/DELETE /api/seller/me/logo` - seller analog (`role=seller`, `bff_seller_refresh_token`, `Path=/api/seller/auth`).
- `POST /api/admin/auth/login|logout`, `GET /api/admin/auth/session` - admin cookie
  checked against `BFF_ADMIN_TOKEN`; all `/api/admin/**` require `ROLE_ADMIN` cookie filter.
- `GET /api/products`, `GET /{id}`, `POST /api/products/lookup` (1-200 ids): public fields +
  `images[]` from media-service (fail-open); `GET /api/media/{mediaId}/{variant}` public bytes
  (ETag/cache); `GET /api/banners` public ordered banners; `/healthz`, `/actuator/**` open.
Customer access JWT required (`ROLE_CUSTOMER`, sanitized views):
- `/api/payment-methods` list/get/bind (`Idempotency-Key`)/default/revoke; no raw card
  data, `customerId` or `mandateId` in responses.
- `/api/orders` create (`Idempotency-Key`, `customerId` from JWT), list with
  `status`/pagination, `GET /{id}` composite `{order, payment|null, notifications}`
  with ownership; payment normalized `PENDING|SUCCEEDED|DECLINED|FAILED` + safe
  `failureReason`; new order (`201`) clears server cart best-effort, replay `200` keeps it.
- `/api/cart` read/add/set/remove/clear/merge; `customerId` from JWT only; catalog
  validation/enrichment via `POST /api/products/lookup`; `unavailableReason` values
  `product_not_found|product_inactive|out_of_stock|insufficient_stock`; only available
  lines count in totals; raw cart fields hidden; conflict codes forwarded.
- `/api/notifications` list/get/read/read-all scoped to JWT `customerId` (no internal fields).
Seller access JWT required (`ROLE_SELLER`, `sellerId` only from JWT):
- `/api/seller/products` list/create/get/update/delete + `/{id}/stock` GET/PUT and
  `/stock/adjustments` POST (`Idempotency-Key`); create forces JWT `sellerId`; every
  operation verifies ownership, foreign/unknown -> `404 product_not_found` without mutation.
- `/api/seller/products/{id}/images` GET/POST (multipart `file`), `/images/order` PUT
  `{mediaIds}`, `/images/{mediaId}` DELETE - ownership checked before media-service calls.
- `/api/seller/orders` list/status/pagination, `/{id}` detail, `/api/seller/revenue`;
  proxy order-service seller reads with JWT `sellerId`; only own items/revenue returned.
Admin session required (full operational fields): `/api/admin/customers`,
`/api/admin/sellers`, `/api/admin/products` (+ stock/images/avatars/logos),
`/api/admin/orders`, `/api/admin/payment-conflicts` (+ resolve audit), `/api/admin/payments` (+ manual reconciliation),
`/api/admin/notifications`, `/api/admin/banners` (upload/order/delete).

Access JWT (`typ=access`, HS256, `BFF_JWT_SECRET` >=32 bytes) is validated locally, then
directory `auth-state` (`sid`+`ver`) is checked on every protected request (fail closed).
Refresh JWT (`typ=refresh`) is HttpOnly/SameSite=Lax (`Secure` via `BFF_COOKIE_SECURE`),
rotated via directory sessions; reuse revokes family. Password change revokes sessions
and clears cookie. Errors unified `ProblemDetail + code`; upstream 4xx keep status/code,
5xx -> `502 upstream_error`, unavailable -> `503`, timeout -> `504`; multipart -> `413 media_too_large`.

## Code map
- `api/` - controllers (`Auth`, `SellerAuth`, `SellerCatalog`, `SellerOrders`, `Media`,
  `Banners`, seller/admin media controllers, admin controllers), `BffExceptionHandler`, `HealthController`.
- `application/` - `AuthService`, `WalletService`, `OrderFacade`, `CartFacade`,
  `NotificationFacade`, `MediaFacade` (uploads/reorder/delete, fail-open enrichment),
  `CustomerViewMapper`, `IdempotencyKeys`, typed exceptions.
- `security/` - `SecurityConfiguration`, `JwtTokenService`, `AuthCookieService`,
  `AdminSessionFilter`, `SessionStateFilter`, `SecurityErrorHandler`, `SessionService`.
- `upstream/` - `UpstreamHttpClient`/factory, eight clients (`Order`, `Payment`, `Notification`,
  `Product`, `Customer`, `Seller`, `Cart`, `MediaClient` multipart/binary) + typed DTOs.
- `config/` - `BffProperties`, CORS `WebConfiguration` (allows `Authorization`).

## Config
`ORDER_SERVICE_URL`, `PAYMENT_SERVICE_URL`, `PRODUCT_SERVICE_URL`,
`CUSTOMER_SERVICE_URL`, `CUSTOMER_SERVICE_TOKEN`, `SELLER_SERVICE_URL`,
`SELLER_SERVICE_TOKEN`, `NOTIFICATION_SERVICE_URL`, `CART_SERVICE_URL`,
`CART_SERVICE_TOKEN`, `MEDIA_SERVICE_URL`, `MEDIA_SERVICE_TOKEN`,
`MEDIA_SERVICE_CONNECT_TIMEOUT`, `MEDIA_SERVICE_REQUEST_TIMEOUT`,
`PAYMENT_SERVICE_ADMIN_TOKEN`, `BFF_SESSION_SECRET`, `BFF_SESSION_TTL`, `BFF_COOKIE_SECURE`,
`BFF_ADMIN_TOKEN`, `BFF_MANDATE_TERMS_VERSION`, `BFF_JWT_SECRET`, `BFF_ACCESS_TOKEN_TTL`
(`15m`), `BFF_REFRESH_TOKEN_TTL` (`7d`), `BFF_ALLOWED_ORIGINS`, `BFF_UPSTREAM_*_TIMEOUT`,
`OTEL_EXPORTER_OTLP_*`.

## Tests
`./mvnw test` (`mvnw.cmd test`). Stub HTTP + MockMvc, no Docker required. Coverage:
JWT login/refresh/rotation/logout/password change, role isolation, unified 401/403/upstream errors,
session-state revocation, plus-email query encoding, admin cookie,
catalog/wallet/idempotency/cart/orders/notifications/seller/media ownership, variant proxy, enrichment/banners, CORS.

## Gotchas
- Auth is demo-only: customer/seller passwords BCrypt in directory services (seeds `qwerty`);
  admin shared `BFF_ADMIN_TOKEN`. Never log passwords/hashes or put tokens in localStorage.
- Customer/seller ids come only from verified JWT claims; never trust ids from JSON/query. Admin endpoints require `bff_admin_session` cookie; conflict resolve never changes terminal order status.
- Never accept PAN/CVV or log request bodies; browser sends only `providerPaymentMethodId` from PSP hosted page (`GET /hosted`).
- Media-service is internal-only (`Authorization: Bearer MEDIA_SERVICE_TOKEN`); BFF is the
  only caller. Never expose upstream media tokens/object keys; image URLs are `/api/media/{id}/{variant}`.
  Media read enrichment fails open with `[]`/`null`.
- `GET /api/orders/{id}` treats payment-service 404 as `payment: null`; ownership mismatch
  -> `404 order_not_found`.
- `POST /api/orders` preserves `201` vs `200` replay and forwards `Idempotency-Key` (max 255);
  cart clear is best-effort only on `201`, so a new cart survives an idempotent retry.
- Upstream query params percent-encode UTF-8 (`+` -> `%2B`, space -> `%20`) so by-email
  lookups work for plus-addressed emails; path segments are appended as-is.
- Cart responses always enriched from live product lookup; never expose raw cart data.
- Seller catalog checks ownership before forwarding mutations; seller orders omit customer
  data and foreign items.
