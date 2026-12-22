# Контракт `bff`

`bff` — stateless frontend-facing backend: прячет сервисные токены, выдаёт
демо-сессии, проксирует сервисные API, нормализует ошибки, собирает композитные
ответы и отдаёт клиенту только безопасный набор данных. Своей БД, Flyway и Kafka у
него нет. Порт приложения — `8080`, в Compose опубликован на `8087`.

Данные карты (PAN/CVV) в Java-сервисы и BFF **не попадают**: ввод карты и 3DS
выполняются на hosted-странице внешнего mock PSP (`payment-gateway`, порт `8082`).

## Аутентификация

Покупатели и продавцы входят по email и паролю; BFF проверяет учётные данные через
`customer-service`/`seller-service` и выдаёт пару JWT (Spring Security resource
server + issuer). Админка осталась на общем токене.

- **Access JWT** — `HS256` (`BFF_JWT_SECRET`, ≥32 байта), TTL
  `BFF_ACCESS_TOKEN_TTL` (по умолчанию `15m`), claims: `sub` (`customerId` или
  `sellerId`), `role=customer|seller`, `sid`, `ver` (`authVersion`), `typ=access`,
  `iss=bff`, `iat`, `exp`, `jti`. Передаётся только в
  `Authorization: Bearer <accessToken>`. Ответы login/register/refresh содержат
  `{"accessToken":"...","tokenType":"Bearer","expiresIn":900,"customer":{...}}`
  (для продавца — поле `seller`). Клиент хранит access-токен только в памяти.
- **Refresh JWT** — отдельный `typ=refresh` с `jti`, `sid`, `ver`, TTL
  `BFF_REFRESH_TOKEN_TTL` (по умолчанию `7d`). Передаётся только в `HttpOnly`,
  `SameSite=Lax`, `Secure` (по `BFF_COOKIE_SECURE`) cookie с узким `Path`:
  `bff_refresh_token` (`/api/auth`) для покупателя и `bff_seller_refresh_token`
  (`/api/seller/auth`) для продавца. При каждом refresh токен ротируется; записи
  сессий (`sid`, `jti`, `authVersion`, `expiresAt`, `revokedAt`) хранятся в БД
  `customer-service`/`seller-service` (BFF остаётся stateless). Повтор уже
  использованного refresh-токена отзывает всю `sid`.
- BFF проверяет подпись/`exp`/`iss`/`typ`/`role` access-токена локально и на каждом
  защищённом запросе проверяет в directory-сервисе, что сессия `sid` активна и
  `ver` совпадает с текущим `authVersion`. После logout, ротации с replay или смены
  пароля старые access/refresh-токены перестают работать сразу; при недоступности
  directory защиты fail closed (`502`/`503`/`504`).
- `customerId` для клиентских endpoint'ов и `sellerId` для seller-endpoint'ов
  берутся **только из проверенного access JWT** (`sub`); значения из
  параметров/тела запроса не используются.
- Пароли хранятся только как BCrypt-хеши в directory-сервисах (демо-пароль
  `qwerty`); политика: непустой, 6–72 байта UTF-8, не trim'ится. Неверный email и
  пароль возвращают одинаковый `401 invalid_credentials`; пароль/хеш не попадают в
  ответы и логи.

### Публичные endpoints аутентификации покупателя

| Метод и путь | Тело | Ответ |
| --- | --- | --- |
| `POST /api/auth/register` | `{"email": "...", "name": "...", "password": "..."}` | `201` + `{accessToken, tokenType:"Bearer", expiresIn, customer}` + `Set-Cookie: bff_refresh_token`; дубликат email → `409 duplicate_email` |
| `POST /api/auth/login` | `{"email": "...", "password": "..."}` | `200` + auth-ответ + `Set-Cookie: bff_refresh_token`; неверные данные → `401 invalid_credentials` |
| `POST /api/auth/refresh` | cookie `bff_refresh_token` | `200` + новый auth-ответ + ротированный `Set-Cookie`; невалидный/отозванный/повторный refresh → `401 unauthorized` и cookie очищается |
| `POST /api/auth/logout` | cookie `bff_refresh_token` | `204`, сессия отзывается (best-effort), cookie очищается (`Max-Age=0`) |
| `GET /api/me` | `Authorization: Bearer <access>` | `200` + текущий профиль или `401 unauthorized` |
| `PUT /api/me` | `{"email": "...", "name": "..."}` | `200` + обновлённый профиль; `customerId` из JWT, `409 duplicate_email` при занятом email |
| `PUT /api/me/password` | `{"currentPassword": "...", "newPassword": "..."}` | `204`, все сессии покупателя отзываются, refresh-cookie очищается; неверный текущий пароль → `400 invalid_current_password`, политика пароля → `400 validation_error` |

### Аутентификация продавца

Парольная, через `POST /v1/sellers/authenticate` и refresh-сессии
`seller-service`; отдельная cookie `bff_seller_refresh_token` (`Path=/api/seller/auth`)
и отдельный access JWT с `role=seller`. Покупательский токен не принимается на
`/api/seller/**`, продавцовый — на покупательских endpoint'ах (`403 forbidden`).

| Метод и путь | Тело | Ответ |
| --- | --- | --- |
| `POST /api/seller/auth/login` | `{"email": "...", "password": "..."}` | `200` + `{accessToken, tokenType:"Bearer", expiresIn, seller}` + `Set-Cookie: bff_seller_refresh_token`; неверные данные → `401 invalid_credentials` |
| `POST /api/seller/auth/refresh` | cookie `bff_seller_refresh_token` | `200` + новый auth-ответ + ротированный `Set-Cookie`; ошибка → `401 unauthorized` и cookie очищается |
| `POST /api/seller/auth/logout` | cookie `bff_seller_refresh_token` | `204`, сессия отзывается (best-effort), cookie очищается |
| `GET /api/seller/me` | `Authorization: Bearer <access>` | `200` + профиль продавца или `401 unauthorized` |
| `PUT /api/seller/me` | `{"name": "...", "email": "..."}` | `200` + обновлённый профиль; `sellerId` из JWT, `409 duplicate_email` |
| `PUT /api/seller/me/password` | `{"currentPassword": "...", "newPassword": "..."}` | `204`, все сессии продавца отзываются, refresh-cookie очищается; ошибки как у покупателя |

### Админская аутентификация

Без изменений: отдельная подписанная HMAC-cookie `bff_admin_session` (`HttpOnly`,
`SameSite=Lax`, `Path=/`), вход по `BFF_ADMIN_TOKEN` (локально
`local-admin-token`). Админские endpoints не используют JWT покупателя/продавца.

| Метод и путь | Тело | Ответ |
| --- | --- | --- |
| `POST /api/admin/auth/login` | `{"token": "..."}` | `204` + `Set-Cookie: bff_admin_session`; неверный токен → `401 unauthorized` |
| `POST /api/admin/auth/logout` | — | `204`, cookie очищается |
| `GET /api/admin/auth/session` | cookie `bff_admin_session` | `200 {"authenticated": true}` или `401` |

Все `/api/admin/**`, кроме `/api/admin/auth/**`, требуют валидную admin-cookie.

## Каталог (публичный)

| Метод и путь | Описание |
| --- | --- |
| `GET /api/products?page=&size=&active=&sellerId=&q=&sort=&direction=` | Страница каталога; параметры пробрасываются в `product-service` |
| `GET /api/products/{productId}` | Карточка товара |
| `POST /api/products/lookup` | `{"productIds": ["..."]}` (1–200 id) — пакетное чтение для гостевой корзины; отсутствующие id опускаются, ответ `{"items": [CustomerProductResponse]}` |

Клиентская карточка товара (и элементы публичного lookup) содержит только витринные поля:

```json
{
  "id": "44444444-4444-4444-4444-444444444444",
  "sku": "COFFEE",
  "sellerId": "77777777-7777-4777-8777-777777777777",
  "name": "Coffee",
  "description": "Roasted coffee beans",
  "unitPrice": 21.25,
  "currency": "USD",
  "active": true,
  "availableQuantity": 100,
  "lowStock": false,
  "images": [
    {
      "id": "99999999-9999-4999-8999-999999999999",
      "primary": true,
      "position": 0,
      "originalUrl": "/api/media/99999999-9999-4999-8999-999999999999/original",
      "largeUrl": "/api/media/99999999-9999-4999-8999-999999999999/large",
      "mediumUrl": "/api/media/99999999-9999-4999-8999-999999999999/medium",
      "thumbUrl": "/api/media/99999999-9999-4999-8999-999999999999/thumb",
      "contentType": "image/png",
      "width": 1200,
      "height": 600
    }
  ]
}
```

Технические поля (`version`, `stockVersion`, `lowStockThreshold`, timestamps) в
клиентский ответ не входят. Страница — `{items, page, size, totalElements,
totalPages}`. `images` подмешивается BFF из `media-service` (fail-open: при
недоступности медиа-сервиса каталог отдаётся с `images: []`). `Customer` и `Seller`
в ответах BFF дополнительно содержат `avatar`/`logo` (`MediaImage | null`).
Ошибки `product_not_found`, `validation_error` и т.д. пробрасываются с исходным
HTTP-статусом и кодом.

## Медиа и баннеры

| Метод и путь | Доступ | Описание |
| --- | --- | --- |
| `GET /api/media/{mediaId}/{variant}` | публичный | Байты варианта (`original|large|medium|thumb`) с `ETag`, `Cache-Control: immutable`, `nosniff`; `404 media_not_found` |
| `GET /api/banners` | публичный | Упорядоченный список баннеров главной (`MediaImage[]`), fail-open `[]` |
| `POST /api/me/avatar` | Bearer покупателя | `multipart/form-data` часть `file`; замена аватара, `201 MediaImage` |
| `DELETE /api/me/avatar` | Bearer покупателя | Удалить аватар (`204`) |
| `POST /api/seller/me/logo` | Bearer продавца | `multipart/form-data` часть `file`; замена логотипа, `201 MediaImage` |
| `DELETE /api/seller/me/logo` | Bearer продавца | Удалить логотип (`204`) |

Лимиты и форматы проверяет `media-service`: JPEG/PNG/WebP до 5 МБ, до 10 фото на
товар/баннеры; ошибки `invalid_image` 400, `media_too_large` 413,
`unsupported_media_type` 415, `media_limit_exceeded`/`media_order_conflict` 409,
`media_not_found` 404. BFF ограничивает multipart 5 МБ (6 МБ запрос).


## Кошелёк (требуется Bearer access JWT покупателя)

| Метод и путь | Описание |
| --- | --- |
| `GET /api/payment-methods` | Массив карт клиента |
| `GET /api/payment-methods/{paymentMethodId}` | Карта клиента |
| `POST /api/payment-methods` | Привязка токена, полученного от PSP; требуется `Idempotency-Key` |
| `POST /api/payment-methods/{id}/default` | Сделать карту основной (`200` + карта) |
| `DELETE /api/payment-methods/{id}` | Отзыв карты (`204`) |

Клиентская карта не содержит внутренних идентификаторов и 3DS-полей:

```json
{
  "id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
  "brand": "visa",
  "last4": "4242",
  "expMonth": 12,
  "expYear": 2030,
  "status": "ACTIVE",
  "isDefault": true,
  "createdAt": "2026-12-04T12:00:00Z",
  "revokedAt": null
}
```

### Сценарий привязки через hosted-страницу PSP

1. Приложение открывает hosted-страницу mock PSP (в popup/iframe или отдельным
   окном с `returnUrl`), например
   `http://localhost:8082/hosted?customerId=<customerId>&origin=http://localhost:5173`
   (доступны также `returnUrl` и `termsVersion`, по умолчанию `2026-12`).
2. Пользователь вводит карту на странице PSP. Страница сама вызывает публичные
   same-origin endpoint'ы PSP `/hosted/api/payment_methods` и проводит обязательное
   для любой карты 3DS-подтверждение через `/hosted/api/payment_methods/{id}/confirm`.
3. После успеха PSP возвращает `providerPaymentMethodId` (`pm_...`) в приложение:
   - `window.opener.postMessage({type: "psp.payment_method", providerPaymentMethodId,
     status}, origin)` для popup или `window.parent.postMessage(...)` для iframe;
   - либо редирект на `returnUrl?providerPaymentMethodId=...&status=ACTIVE`;
   - либо показывает токен на странице для ручного копирования.
4. Приложение вызывает `POST /api/payment-methods` с телом
   `{"providerPaymentMethodId": "pm_..."}` и заголовком `Idempotency-Key`.
5. BFF вызывает `payment-service POST /api/payment-methods` с `customerId` из
   сессии, токеном PSP и mandate `UNSCHEDULED` (`termsVersion =
   BFF_MANDATE_TERMS_VERSION`); `payment-service` проверяет токен через PSP `GET
   /v1/payment_methods/{id}` и сохраняет только masked-метаданные.

- `Idempotency-Key` обязателен (непустая строка до 255 символов); без него —
  `400 invalid_idempotency_key`.
- Сырые данные карты в BFF не принимаются: запрос с полем `card` вместо
  `providerPaymentMethodId` получает `400 validation_error`.
- BFF не вызывает PSP напрямую и не имеет PSP-токена; PAN/CVV не логируются и не
  сохраняются ни в BFF, ни в `payment-service`, ни в хранилище mock PSP.

## Заказы (требуется Bearer access JWT покупателя)

| Метод и путь | Описание |
| --- | --- |
| `POST /api/orders` | Создание заказа; требуется `Idempotency-Key` |
| `GET /api/orders?status=&page=&size=` | Список заказов текущего клиента |
| `GET /api/orders/{orderId}` | Композитный ответ: заказ, платёж, уведомления |

Тело создания заказа (`customerId` берётся из сессии):

```json
{
  "paymentMethodId": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
  "currency": "USD",
  "items": [
    {"productId": "44444444-4444-4444-4444-444444444444", "quantity": 2}
  ]
}
```

- `Idempotency-Key` пробрасывается в `order-service`; `201` — новый заказ,
  `200` — идемпотентный повтор, `409 idempotency_conflict` — тот же ключ с другим
  телом.
- После нового заказа (`201`) BFF best-effort очищает серверную корзину клиента в
  `cart-service`; идемпотентный повтор (`200`) корзину не очищает, чтобы не удалить
  товары, добавленные после первого заказа. Ошибка очистки логируется, но не меняет
  ответ заказа.
- Список возвращает краткие карточки заказов (без `items`), формат страницы
  `{items, page, size, totalElements, totalPages}`.

`GET /api/orders/{orderId}` проверяет, что `order.customerId` совпадает с сессией;
чужой/неизвестный заказ → `404 order_not_found`. Ответ:

```json
{
  "order": { "...": "OrderResponse с items" },
  "payment": {
    "paymentId": "66666666-6666-6666-6666-666666666666",
    "orderId": "22222222-2222-2222-2222-222222222222",
    "status": "PENDING",
    "amount": 42.50,
    "currency": "USD",
    "cardBrand": "visa",
    "cardLast4": "4242",
    "failureReason": null,
    "createdAt": "2026-11-28T12:00:00Z",
    "completedAt": null
  },
  "notifications": [
    {
      "id": "77777777-7777-4777-8777-777777777777",
      "orderId": "22222222-2222-2222-2222-222222222222",
      "type": "ORDER_CREATED",
      "subject": "Order 22222222 received",
      "body": "Hello, ...",
      "status": "ACCEPTED",
      "createdAt": "2026-11-28T12:00:00Z",
      "readAt": null
    }
  ]
}
```

Клиентский платёж:

- `status` нормализован до `PENDING | SUCCEEDED | DECLINED | FAILED`; внутренние
  статусы сверки (`RECONCILIATION_REQUIRED`, `RECONCILING`,
  `MANUAL_RECONCILIATION_REQUIRED`, `PROCESSING`) показываются как `PENDING`;
- `failureReason` — безопасное сообщение (`Insufficient funds`, `Payment was
  declined`, `Payment could not be processed`) или `null`;
- `gatewayReference`, `declineCode`, `lastError`, `attemptCount`,
  `reconciliationAttemptCount`, `manualRetryCount` клиенту не отдаются;
- `payment` равен `null`, пока платёж ещё не создан (`payment-service` вернул `404`).

Клиентские уведомления содержат только `id`, `orderId`, `type`, `subject`, `body`,
`status`, `createdAt`, `readAt`; `customerId`, `paymentId`, `recipient`,
`attemptCount`, `lastError`, `channel`, `acceptedAt`, `sentAt` остаются только в
админском API.

## Корзина (требуется Bearer access JWT покупателя)

| Метод и путь | Описание |
| --- | --- |
| `GET /api/cart` | Обогащённая корзина из `cart-service` |
| `POST /api/cart/items` | Добавить товар: `{"productId": "...", "quantity": 2}` |
| `PUT /api/cart/items/{productId}` | Заменить количество: `{"quantity": 5}` |
| `DELETE /api/cart/items/{productId}` | Удалить товар (идемпотентно) |
| `DELETE /api/cart` | Очистить корзину |
| `POST /api/cart/merge` | Идемпотентно слить локальную корзину после входа |

`customerId` всегда берётся из сессии; админских endpoint'ов корзины нет. Валюта
не принимается от браузера: BFF берёт её из карточки товара в `product-service`
при `POST /items`, `PUT` и `merge`. Отсутствующий товар — `404 product_not_found`,
неактивный — `409 product_not_available`; в `merge` все товары должны быть в одной
валюте, иначе `409 cart_currency_conflict`. Ошибки `cart-service`
(`cart_currency_conflict`, `cart_quantity_exceeded`, `cart_item_limit_exceeded`)
пробрасываются с исходным статусом и кодом.

Ответ обогащается живыми данными каталога (`POST /api/products/lookup`):

```json
{
  "items": [
    {
      "productId": "44444444-4444-4444-4444-444444444444",
      "quantity": 2,
      "available": true,
      "unavailableReason": null,
      "product": { "...": "клиентская карточка товара" },
      "lineTotal": 42.50
    },
    {
      "productId": "55555555-5555-5555-5555-555555555555",
      "quantity": 1,
      "available": false,
      "unavailableReason": "insufficient_stock",
      "product": { "...": "клиентская карточка товара" },
      "lineTotal": null
    }
  ],
  "totalQuantity": 3,
  "totalAmount": 42.50,
  "currency": "USD",
  "updatedAt": "2026-12-04T12:00:00Z"
}
```

- `unavailableReason`: `product_not_found` (товар не вернулся lookup, `product:
  null`), `product_inactive`, `out_of_stock`, `insufficient_stock`; у доступной
  строки `available=true` и `unavailableReason=null`;
- `lineTotal` и `totalAmount` считаются только по доступным строкам (у
  недоступных `lineTotal=null`); `totalQuantity` включает все строки;
- пустая корзина: `items=[]`, `totalQuantity=0`, `totalAmount=0.00`,
  `currency=null`, `updatedAt=null`;
- сырые поля `cart-service` (`customerId`, `addedAt`/`updatedAt` строк) не
  отдаются;
- лимиты: `quantity` 1..999, не более 100 различных товаров;
- `merge` принимает `{"items":[{"productId":"...","quantity":2}]}` и идемпотентен
  (для каждого товара сохраняется максимум из серверного и локального количества);
- после нового `POST /api/orders` (`201`) BFF best-effort очищает серверную
  корзину; при идемпотентном повторе (`200`) корзина не очищается; ошибка очистки
  логируется, но не отменяет созданный заказ.

## Уведомления (требуется Bearer access JWT покупателя)

| Метод и путь | Описание |
| --- | --- |
| `GET /api/notifications?orderId=&type=&status=&unread=&page=&size=` | Страница уведомлений клиента; `customerId` подставляется из сессии |
| `GET /api/notifications/{notificationId}` | Одно уведомление; чужое/неизвестное → `404 notification_not_found` |
| `POST /api/notifications/{notificationId}/read` | Отметить прочитанным |
| `POST /api/notifications/read-all` | Отметить все прочитанными → `{"updated": n}` |

## Кабинет продавца (требуется Bearer access JWT продавца)

Все ответы ограничены товарами, остатками и заказами текущего продавца; `sellerId`
подставляется из сессии. Для чужих товаров возвращается `404 product_not_found`
без выполнения мутации.

| Метод и путь | Описание |
| --- | --- |
| `GET /api/seller/products?page=&size=&active=&q=&sort=&direction=` | Список своих товаров с операционными полями (`version`, `stockVersion`, остатки) |
| `POST /api/seller/products` | Создание товара; `sellerId` принудительно подставляется из сессии |
| `GET /api/seller/products/{productId}` | Свой товар или `404 product_not_found` |
| `PUT /api/seller/products/{productId}` | Обновление своего товара (`version` обязателен) |
| `DELETE /api/seller/products/{productId}` | Мягкое удаление своего товара (`204`) |
| `GET /api/seller/products/{productId}/stock` | Остаток своего товара |
| `PUT /api/seller/products/{productId}/stock` | Переучёт остатка (`stockVersion`) |
| `POST /api/seller/products/{productId}/stock/adjustments` | Корректировка остатка; требуется `Idempotency-Key` |
| `GET /api/seller/orders?status=&page=&size=` | Заказы, содержащие товары продавца; только его позиции и сумма |
| `GET /api/seller/orders/{orderId}` | Детали заказа продавца; чужой/неизвестный → `404 order_not_found` |
| `GET /api/seller/revenue` | Выручка по валютам: `confirmedRevenue`, `pendingAmount`, счётчики заказов |
| `GET /api/seller/products/{productId}/images` | Фотографии своего товара (`MediaImage[]`) |
| `POST /api/seller/products/{productId}/images` | Загрузка фото (`multipart/form-data`, часть `file`) → `201 MediaImage`; проверка владения товаром |
| `PUT /api/seller/products/{productId}/images/order` | `{mediaIds: [...]}` — порядок и главное фото (первый элемент) |
| `DELETE /api/seller/products/{productId}/images/{mediaId}` | Удалить фото своего товара (`204`) |

## Админские endpoint'ы (`bff_admin_session`)

Админские ответы содержат полные операционные данные сервисов (включая
`gatewayReference`, `lastError`, `attemptCount`, `customerId`, `mandateId` и т.п.).

Клиенты (`customer-service`):

- `GET /api/admin/customers?page=&size=`
- `POST /api/admin/customers` — тело в формате `CreateCustomerRequest` (включая
  обязательный `password`)
- `PUT /api/admin/customers/{customerId}` — тело в формате `UpdateCustomerRequest`

Продавцы (`seller-service`):

- `GET /api/admin/sellers?page=&size=`
- `GET /api/admin/sellers/{sellerId}`
- `POST /api/admin/sellers` — тело `{name, email, password}`
- `PUT /api/admin/sellers/{sellerId}` — тело `{name, email}`; `sellerId` не меняется

Каталог и склад (`product-service`):

- `GET/POST /api/admin/products`, `GET/PUT/DELETE /api/admin/products/{productId}`
- `GET/PUT /api/admin/products/{productId}/stock`
- `POST /api/admin/products/{productId}/stock/adjustments` — требуется
  `Idempotency-Key`
- `GET/POST /api/admin/products/{productId}/images`, `PUT /api/admin/products/{productId}/images/order`,
  `DELETE /api/admin/products/{productId}/images/{mediaId}` — фото любого товара
- `GET/POST /api/admin/customers/{customerId}/avatar`, `DELETE /api/admin/customers/{customerId}/avatar`
- `GET/POST /api/admin/sellers/{sellerId}/logo`, `DELETE /api/admin/sellers/{sellerId}/logo`
- `GET/POST /api/admin/banners`, `PUT /api/admin/banners/order`, `DELETE /api/admin/banners/{mediaId}`

Баннеры и фото в админке — multipart `file`; ответ загрузки `MediaImage` (201),
порядок задаётся `{mediaIds: [...]}`.

Заказы (`order-service` + композитные чтения):

- `GET /api/admin/orders?customerId=&status=&page=&size=`
- `GET /api/admin/orders/{orderId}` — полный `{order, payment, notifications}` без
  проверки владельца и без клиентской редакции полей
- `GET /api/admin/payment-conflicts?resolved=false&reason=&page=0&size=20` — очередь
  конфликтов `payment-results` (`resolved=false` по умолчанию — открытые; `reason`:
  `SUCCEEDED_AFTER_CANCELLED`, `FAILED_AFTER_CONFIRMED`, `OTHER_TERMINAL_CONFLICT`);
  ответ `{items, page, size, totalElements, totalPages}`, сортировка `detectedAt DESC,
  id ASC`
- `POST /api/admin/payment-conflicts/{conflictId}/resolve` — тело
  `{resolution, operator, note}`, `resolution`: `ACKNOWLEDGED` или
  `REFUND_CONFIRMED` (последний только для `SUCCEEDED_AFTER_CANCELLED`); закрывает
  конфликт без изменения терминального статуса заказа/платежа/склада. Ответ — объект
  конфликта: `id`, `eventId`, `orderId`, `paymentId`, `reason`, `currentOrderStatus`,
  `incomingStatus`, `eventType`, `amount`, `currency`, `detectedAt`, `resolvedAt`,
  `resolution`, `resolvedBy`, `notes`. Ошибки: `404 payment_conflict_not_found`,
  `409 payment_conflict_resolved`, `400 invalid_payment_conflict_resolution`.

Платежи (`payment-service`):

- `GET /api/admin/payments?customerId=&status=&page=&size=`
- `GET /api/admin/payments/manual-reconciliation?limit=` (1–200, по умолчанию 50)
- `POST /api/admin/payments/{paymentId}/manual-reconciliation` — тело
  `{mode, operator, note}` (`LOOKUP_ONLY`, `RECONCILE`, `LOOKUP_AND_RETRY`)

Уведомления (`notification-service`):

- `GET /api/admin/notifications?customerId=&orderId=&type=&status=&unread=&page=&size=`
- `GET /api/admin/notifications/{notificationId}`

## Ошибки

BFF отдаёт единый формат `ProblemDetail` (`application/problem+json`) с полем
`code`:

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "Email already exists",
  "code": "duplicate_email"
}
```

| HTTP | code | Когда |
| --- | --- | --- |
| `400` | `validation_error` | невалидное тело/параметр, нарушение Bean Validation, невалидный новый пароль |
| `400` | `invalid_payment_conflict_resolution` | `REFUND_CONFIRMED` для конфликта не `SUCCEEDED_AFTER_CANCELLED` |
| `400` | `invalid_idempotency_key` | отсутствует или слишком длинный `Idempotency-Key` |
| `400` | `invalid_current_password` | неверный текущий пароль при смене |
| `401` | `unauthorized` | нет/просрочен/отозван/неверен access или refresh JWT, невалидна сессия, нет admin-cookie или неверный admin-токен |
| `401` | `invalid_credentials` | неверный email/пароль при входе покупателя или продавца |
| `403` | `forbidden` | роль JWT не подходит для endpoint'а или CORS origin не разрешён |
| `404` | `customer_not_found` / `seller_not_found` / `order_not_found` / `notification_not_found` / `product_not_found` / `media_not_found` / `payment_conflict_not_found` | ресурс не найден или чужой |
| `409` | `duplicate_email`, `idempotency_conflict`, `payment_conflict_resolved`, `product_version_conflict`, `stock_version_conflict`, `binding_error`, `payment_method_state_conflict`, `product_not_available`, `cart_currency_conflict`, `cart_quantity_exceeded`, `cart_item_limit_exceeded`, `media_limit_exceeded`, `media_order_conflict`, ... | доменные конфликты, коды пробрасываются от сервисов |
| `413` | `media_too_large` | файл больше 5 МБ или multipart-лимита |
| `415` | `unsupported_media_type` | не JPEG/PNG/WebP |
| `400` | `invalid_image` | пустой/битый файл изображения |
| `502` | `upstream_error` | upstream вернул `5xx` или невалидный JSON |
| `503` | `upstream_unavailable` | нет соединения с upstream |
| `504` | `upstream_timeout` | таймаут запроса к upstream |

Ошибки `4xx` upstream-сервисов (`ProblemDetail + code`, `{"error","message"}`,
plain `ProblemDetail`) нормализуются в BFF-формат с сохранением HTTP-статуса и
доменного кода (для ошибок без кода используются fallback-коды `validation_error`,
`unauthorized`, `not_found`, `conflict`, `upstream_error`).

## CORS и конфигурация

Разрешённые origin'ы задаются `BFF_ALLOWED_ORIGINS` (через запятую; локально
`http://localhost:5173`). Разрешены `GET/POST/PUT/DELETE/OPTIONS` и заголовки
`Content-Type`, `Accept`, `Authorization`, `Idempotency-Key`; `allowCredentials=true`.
Для HTTP на `localhost` флаг `Secure` у cookie выключен (`BFF_COOKIE_SECURE=false`).

| Env | Назначение |
| --- | --- |
| `ORDER_SERVICE_URL` / `PAYMENT_SERVICE_URL` / `PRODUCT_SERVICE_URL` | внутренние URL сервисов |
| `CUSTOMER_SERVICE_URL` / `CUSTOMER_SERVICE_TOKEN` | клиентский справочник и сервисный Bearer-токен |
| `SELLER_SERVICE_URL` / `SELLER_SERVICE_TOKEN` | справочник продавцов и сервисный Bearer-токен |
| `NOTIFICATION_SERVICE_URL` | сервис уведомлений |
| `CART_SERVICE_URL` / `CART_SERVICE_TOKEN` | серверная корзина и её Bearer-токен |
| `MEDIA_SERVICE_URL` / `MEDIA_SERVICE_TOKEN` | медиа-сервис и его сервисный Bearer-токен |
| `MEDIA_SERVICE_CONNECT_TIMEOUT` / `MEDIA_SERVICE_REQUEST_TIMEOUT` | таймауты медиа-клиента (по умолчанию `2s`/`20s`) |
| `PAYMENT_SERVICE_ADMIN_TOKEN` | Bearer для admin-ручек `payment-service` |
| `BFF_SESSION_SECRET` / `BFF_SESSION_TTL` / `BFF_COOKIE_SECURE` | подпись/параметры admin-cookie (`bff_admin_session`) и флаг `Secure` для refresh-cookie |
| `BFF_JWT_SECRET` | HMAC-секрет access/refresh JWT (≥32 байта; обязателен) |
| `BFF_ACCESS_TOKEN_TTL` / `BFF_REFRESH_TOKEN_TTL` | TTL access/refresh JWT (по умолчанию `15m`/`7d`) |
| `BFF_ADMIN_TOKEN` | токен входа в админку |
| `BFF_MANDATE_TERMS_VERSION` | версия условий mandate для привязки карты |
| `BFF_ALLOWED_ORIGINS` | CORS allowlist |
| `BFF_UPSTREAM_CONNECT_TIMEOUT` / `BFF_UPSTREAM_REQUEST_TIMEOUT` | таймауты upstream (по умолчанию `2s`/`5s`) |
| `OTEL_EXPORTER_OTLP_*` | OpenTelemetry |

Служебные endpoint'ы: `GET /healthz` → `{"status":"ok"}`,
`GET /actuator/health`, `GET /actuator/prometheus`.

## Метрики

- `bff.upstream.requests` → `bff_upstream_requests_total{upstream, result}`:
  `upstream` — `order-service`, `payment-service`, `product-service`,
  `customer-service`, `seller-service`, `notification-service`, `cart-service`,
  `media-service`; `result` — `success`,
  `client_error`, `server_error`, `timeout`, `unavailable`.
- Стандартные `http.server.requests` и JVM-метрики через Actuator.
