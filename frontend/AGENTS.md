# AGENTS.md - frontend

## Role

Angular 22 standalone / signals / zoneless frontend with the Angular CLI application
builder (Vite dev server and proxy). Talks only to `bff` over `/api` and to the Go
`payment-gateway` hosted page for card entry/3DS. No secret tokens or PAN/CVV are
stored in browser code. Dev server: `http://localhost:5173`; `/api` proxied to BFF
`http://localhost:8087` via `proxy.conf.json`. Contract: `docs/contracts/bff.md`.

## Commands

Node >= 22.22 / 24.15 is required by Angular CLI 22 (not installed on every
machine; Docker `node:24-alpine` works for build/test):

- `npm install`
- `npm start` - dev server on port 5173 with proxy
- `npm run build` - production build to `dist/frontend/browser`
- `npm test -- --watch=false` - Vitest unit tests
- Makefile targets: `make frontend-install`, `make frontend-build`
  (require local Node/npm); container: `make up` (Compose service `frontend`,
  nginx on `5173`). Tests: `npm test -- --watch=false` above.
- Docker: multi-stage `Dockerfile` (node build -> nginx); `nginx.conf` serves SPA
  (`try_files ... /index.html`), `/healthz`, and proxies `/api/` to `http://bff:8080`;
  `/docker-entrypoint.d/40-runtime-config.sh` generates `/config.js` from
  `API_BASE_URL` and `PAYMENT_GATEWAY_HOSTED_URL` at container start.
- `public/config.js` is the dev default for `window.__APP_CONFIG__`; `src/index.html`
  loads it before the Angular bundle. Keep runtime config out of the JS bundle so the
  same image can point at another PSP URL via `PAYMENT_GATEWAY_HOSTED_URL`.

## Structure

- `src/app/core/models/api.models.ts` - typed BFF contracts: client/seller DTOs
  (`Product`, `PaymentMethod`, `Order`, `Payment`, `Notification`, `OrderDetail`,
  `Seller`, `SellerOrder*`, `SellerRevenue`) and admin DTOs (`AdminProduct`, stock/queue, `PaymentConflict`).
- `src/app/core/*.service.ts` - `SessionService` (signals, JWT access in memory, profile),
  `CatalogService`, `WalletService`, `OrdersService`, `NotificationsService`,
  `SellerService`, `AdminService` (incl. payment-conflict queue/resolve), `MediaService` (upload/list/reorder/delete),
  `CartService` (guest local + server via BFF), `PspHostedService`; `WalletService` hides `REVOKED`.
- `src/app/core/guards.ts` - `customerGuard` (`/login?returnUrl=`), `sellerGuard`
  (`/seller/login?returnUrl=`) and `adminGuard` (`/admin/login?returnUrl=`).
- `src/app/core/auth.interceptor.ts` - adds `Authorization: Bearer` (access in memory),
  single-flight refresh on `401`, retry once, clear/redirect on failure;
  `credentials.interceptor.ts` keeps `withCredentials: true` for cookies.
- `src/app/core/api.utils.ts` - `newIdempotencyKey`, `compactParams`, `toApiErrorInfo`, formatters;
  `media.utils.ts` - `primaryImage`, image URL/file validation (JPEG/PNG/WebP, 5 MB).
- `src/app/core/status.utils.ts` - UI labels/badge classes for order, payment, notification, conflict statuses.
- `src/app/pages/` - lazy pages: catalog/product, login/register, account tabs (overview,
  profile, orders/detail, wallet, notifications), seller login + cabinet (overview,
  products/form + stock, orders/detail, profile), admin shell + all admin sections (real API).
- `src/app/shared/` - `product-images-editor` (seller/admin gallery), `profile-image-editor`;
  `app.routes.ts` - lazy routes, account/seller/admin guards, legacy redirects to account.
- `src/app/app.ts/html` - shell/header/nav; `src/styles.css` - global design system.

## Integration rules

- API base URL is `/api` (Vite proxy locally or nginx proxy in the container to BFF);
  PSP hosted URL default `http://localhost:8082/hosted` in `core/config.ts`; both
  can be overridden at runtime via `window.__APP_CONFIG__` (`public/config.js` or
  nginx-generated `/config.js`) before bootstrap.
- Card flow: `PspHostedService.bindCard(customerId)` opens
  `GET /hosted?customerId=...&origin=<window.location.origin>` in a popup; the page
  completes 3DS itself and sends `{type: 'psp.payment_method', providerPaymentMethodId,
  status}` via `window.opener.postMessage`. Angular checks `event.origin` equals the
  PSP origin and then calls `POST /api/payment-methods` with `Idempotency-Key`.
  Never add card number/CVV fields to Angular forms or send them to BFF.
- `Idempotency-Key` (prefix `order-`/`bind-`): generate once per checkout/bind attempt
  and keep it for retries; reset when cart/card selection changes.
- Order detail polls `GET /api/orders/{id}` every 1.5s while status is `PENDING`
  (no WebSocket/SSE; payment can be `null` until `OrderCreated` is processed).
- Customer-facing BFF data is already sanitized; do not expect/admin fields
  (`gatewayReference`, `lastError`, `attemptCount`, etc.). Admin routes use full
  `Admin*` DTOs from `AdminService` (`listAllCustomers`/`listAllSellers` load all pages).
- Customer/seller endpoints derive ids only from the verified JWT subject; never pass
  `customerId`/`sellerId` from browser state or call admin endpoints. Access token stays
  in memory (never localStorage), refresh token is HttpOnly cookie; login/register forms
  require password and profile pages support password change (revokes all sessions).
- Buyer account profile edit uses `PUT /api/me`; seller product create omits/ignores
  client `sellerId`; stocktake sends required `reason`, stock adjust uses stable `Idempotency-Key` (`adjust-`).
- Media: image URLs come from BFF (`/api/media/{id}/{variant}`: `thumb` cards/cart,
  `medium` lists, `large` gallery); uploads send `FormData` field `file`; client validates
  JPEG/PNG/WebP ≤5 MB; max 10 product/banner images; avatar/logo replace one image; never call MinIO/direct keys.
- Cart is hybrid: guests keep only `{productId, quantity}` in `localStorage`
  (`order-demo-cart-v1`) and refresh live prices/availability via public
  `POST /api/products/lookup`; signed-in customers use `/api/cart/**` (never send
  `customerId` or currency). `CartService` switches on session `customer`, enforces one
  currency for guests, pre-validates/merges local lines via `POST /api/cart/merge`
  (skips unavailable/other-currency lines, clears local on success/permanent rejection),
  renders live availability, blocks unavailable checkout; resets only on new order `201` (replay `200` reloads).

## Gotchas
- Angular 22 standalone components/signals/zoneless, new control flow (`@if`/`@for`), Vitest; file naming style 2025 (`app.ts`, `catalog-page.ts`).
- Auth is demo-only: customer/seller login by email + BCrypt password (`qwerty` seeds),
  access/refresh JWT with server-tracked refresh sessions; admin shared token; profile/password endpoints exist.
- UI copy is user-facing only: no architecture/implementation/demo notes (BFF, services,
  JWT/cookies/tokens, server/browser storage, Idempotency-Key, hosted PSP/gateway/polling,
  API/endpoint, placeholder) or internal IDs/versions.
- Admin sections use admin APIs: overview stats, products/form+stock+photos, orders/detail, payments/manual reconciliation, payment conflicts queue/resolve (`ACKNOWLEDGED`; `REFUND_CONFIRMED` only for `SUCCEEDED_AFTER_CANCELLED`, operator/note required), notifications, banners, customers/sellers (+avatar/logo); stock adjust uses `Idempotency-Key` (`adjust-`).
- No product categories/cancel/refund/payouts/commissions; product photos/gallery, seller logos, customer avatars, site banners exist; order detail shows only seller-owned lines.
- In container nginx talks to `bff:8080` (same-origin `/api`, no browser CORS); local Vite dev on other BFF/PSP URLs: update `proxy.conf.json`/`window.__APP_CONFIG__`.
