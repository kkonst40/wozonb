# Контракт REST API `order-service`

Заказы создаются через `order-service` и асинхронно завершаются по результату
платежа из `payment-results`: `PENDING` → `CONFIRMED` или `CANCELLED`. Базовый путь —
`/api/orders`, ошибки — `ProblemDetail` с полем `code`.

## `POST /api/orders`

Требуется `Idempotency-Key` (до 255 символов). Тело:

```json
{
  "customerId": "33333333-3333-3333-3333-333333333333",
  "paymentMethodId": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
  "currency": "USD",
  "items": [
    {"productId": "44444444-4444-4444-4444-444444444444", "quantity": 2}
  ]
}
```

- Новый заказ — `201`, повтор с тем же ключом и тем же телом — `200` и тот же
  заказ, тот же ключ с другим телом — `409 idempotency_conflict`.
- Названия и цены товаров берутся из `product-service`; валюта заказа должна
  совпадать с валютой каждого товара.
- `sellerId` каждого товара берётся из ответа lookup `product-service` и
  сохраняется снимком в `order_items.seller_id`; клиент не может его подменить.
- Ответ — `OrderResponse`: `id`, `customerId`, `paymentMethodId`, `status`,
  `currency`, `totalAmount`, `createdAt`, `cancellationReason`, `items[]`
  (`lineNumber`, `productId`, `productName`, `quantity`, `unitPrice`).

## `GET /api/orders/{orderId}`

Возвращает `OrderResponse` с позициями; неизвестный id — `404 order_not_found`,
невалидный UUID — `400 validation_error`.

## `GET /api/orders?customerId=&status=&page=0&size=20`

Список заказов (краткие карточки без `items`), сортировка `createdAt DESC`, при
равенстве — по `id ASC`. Параметры `customerId` и `status`
(`PENDING|CONFIRMED|CANCELLED`) опциональны — клиентский BFF всегда передаёт
`customerId` из сессии, админка может запрашивать все заказы или фильтровать.
`page >= 0`, `1 <= size <= 100`. Невалидный `status`/пагинация — `400 validation_error`.

```json
{
  "items": [
    {
      "id": "22222222-2222-2222-2222-222222222222",
      "customerId": "33333333-3333-3333-3333-333333333333",
      "paymentMethodId": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
      "status": "PENDING",
      "currency": "USD",
      "totalAmount": 42.50,
      "createdAt": "2026-11-28T12:00:00Z",
      "cancellationReason": null
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

## Seller read API (`/api/seller`)

Внутренние endpoint'ы для BFF кабинета продавца. `sellerId` передаётся BFF из
seller-сессии; наружу клиенту эти endpoint'ы не проксируются с произвольным
`sellerId`. Возвращаются только позиции продавца; данные покупателя и чужие
позиции не раскрываются. `sellerId` и `status` обязательны/опциональны согласно
параметрам ниже.

### `GET /api/seller/orders?sellerId=&status=&page=0&size=20`

Страница заказов, в которых есть хотя бы одна позиция с `sellerId`, сортировка
`createdAt DESC`, затем `id ASC`. `status` (`PENDING|CONFIRMED|CANCELLED`)
опционален. Ответ:

```json
{
  "items": [
    {
      "orderId": "22222222-2222-2222-2222-222222222222",
      "status": "CONFIRMED",
      "currency": "USD",
      "createdAt": "2026-11-28T12:00:00Z",
      "cancellationReason": null,
      "itemCount": 1,
      "totalQuantity": 2,
      "sellerTotalAmount": 42.50
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

- `itemCount` — число строк продавца в заказе;
- `totalQuantity` — сумма количеств по строкам продавца;
- `sellerTotalAmount` — сумма `quantity * unitPrice` только по строкам продавца.

### `GET /api/seller/orders/{orderId}?sellerId=`

Детали заказа только с позициями продавца. Если заказа нет или в нём нет позиций
этого продавца — `404 order_not_found`. Ответ содержит те же поля, что и
элемент списка, плюс:

```json
{
  "items": [
    {
      "lineNumber": 1,
      "productId": "44444444-4444-4444-4444-444444444444",
      "productName": "Coffee",
      "quantity": 2,
      "unitPrice": 21.25,
      "lineTotal": 42.50
    }
  ]
}
```

### `GET /api/seller/revenue?sellerId=`

Агрегат по валютам на основе позиций продавца:

```json
{
  "items": [
    {
      "currency": "USD",
      "confirmedRevenue": 42.50,
      "confirmedOrders": 1,
      "pendingAmount": 21.25,
      "pendingOrders": 1,
      "cancelledOrders": 1
    }
  ]
}
```

- `confirmedRevenue`/`confirmedOrders` — только заказы `CONFIRMED`;
- `pendingAmount`/`pendingOrders` — только `PENDING`, в выручку не входит;
- `cancelledOrders` — количество `CANCELLED` заказов продавца;
- комиссии, возвраты и выплаты не считаются; это gross-сумма позиций продавца.

### Примечания

- Позиции, созданные до миграции `V10` (или иным способом без `seller_id`), не
  попадают в seller read API.
- `GET /api/orders` и `GET /api/orders/{orderId}` не меняют формат ответа.

## Конфликты платежей (`/api/admin/payment-conflicts`)

Внутренние endpoint'ы для BFF-админки (BFF проверяет admin-cookie). Терминальные
статусы заказов (`CONFIRMED`/`CANCELLED`) неизменяемы: разрешение конфликта
обновляет только запись `payment_conflicts` (`resolvedAt`, `resolution`, `resolvedBy`,
`notes`), не меняет заказ/платёж/склад и не публикует события.

### `GET /api/admin/payment-conflicts?resolved=false&reason=&page=0&size=20`

`resolved` (`false` по умолчанию — только открытые, `true` — закрытые), `reason`
(`SUCCEEDED_AFTER_CANCELLED`, `FAILED_AFTER_CONFIRMED`, `OTHER_TERMINAL_CONFLICT`)
опциональны; `page >= 0`, `1 <= size <= 100`. Сортировка `detectedAt DESC, id ASC`.

```json
{
  "items": [
    {
      "id": "99999999-9999-9999-9999-999999999999",
      "eventId": "55555555-5555-5555-5555-555555555555",
      "orderId": "22222222-2222-2222-2222-222222222222",
      "paymentId": "66666666-6666-6666-6666-666666666666",
      "reason": "SUCCEEDED_AFTER_CANCELLED",
      "currentOrderStatus": "CANCELLED",
      "incomingStatus": "SUCCEEDED",
      "eventType": "PaymentSucceeded",
      "amount": 42.50,
      "currency": "USD",
      "detectedAt": "2026-12-22T12:00:00Z",
      "resolvedAt": null,
      "resolution": null,
      "resolvedBy": null,
      "notes": null
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

### `POST /api/admin/payment-conflicts/{conflictId}/resolve`

```json
{
  "resolution": "REFUND_CONFIRMED",
  "operator": "admin",
  "note": "Возврат выполнен вручную в PSP"
}
```

- `resolution`: `ACKNOWLEDGED` — допустим для любого конфликта; `REFUND_CONFIRMED` —
  только для `SUCCEEDED_AFTER_CANCELLED` (подтверждение внешнего возврата/сторно,
  система деньги не возвращает).
- `operator` обязателен (1–255 символов), `note` обязателен (1–1000 символов).
- Ответ `200` — обновлённый объект конфликта (как элемент списка) с непустыми
  `resolvedAt`, `resolution`, `resolvedBy`, `notes`.
- Неизвестный id → `404 payment_conflict_not_found`; уже разрешённый →
  `409 payment_conflict_resolved`; несовместимая пара `reason`/`resolution` →
  `400 invalid_payment_conflict_resolution`.

## Ошибки

`ProblemDetail + code`: `validation_error` (400), `invalid_idempotency_key` (400),
`invalid_payment_conflict_resolution` (400), `payment_conflict_not_found` (404),
`payment_conflict_resolved` (409), `idempotency_conflict` (409), `order_not_found` (404),
`invalid_order` (422), `insufficient_stock` (422 + `items`),
`inventory_reservation_conflict` (409), `catalog_unavailable`/`inventory_unavailable`
(503), `catalog_invalid_response`/`inventory_invalid_response` (502). Статус меняется
только асинхронно по `payment-results`; `PaymentTimedOut` переводит `PENDING` в
`CANCELLED` с `cancellationReason = PAYMENT_TIMEOUT` (окончательно, поздние события
не меняют статус), отдельного API отмены заказа нет.
