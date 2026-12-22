# Контракт склада `product-service`

Склад принадлежит `product-service`. `order-service` синхронно создаёт резерв
перед сохранением заказа, а `product-service` подтверждает или освобождает его
по событиям `payment-results`. Аутентификация в локальной конфигурации
отсутствует. Товарная карточка описана в `docs/contracts/product-catalog.md`.

## Модель

- `onHand` — физический остаток;
- `reserved` — остаток, занятый активными резервами;
- `available = onHand - reserved`;
- `stockVersion` — отдельная версия складской строки;
- `lowStockThreshold` — nullable порог; `lowStock = available <= threshold`.

Резерв имеет статус `ACTIVE`, `CONFIRMED`, `RELEASED` или `EXPIRED`.
`orderId` — ключ идемпотентности резерва.

## Админский склад

### `GET /api/products/{productId}/stock`

```json
{
  "productId": "44444444-4444-4444-4444-444444444444",
  "onHand": 100,
  "reserved": 2,
  "available": 98,
  "lowStockThreshold": 10,
  "lowStock": false,
  "stockVersion": 7,
  "updatedAt": "2026-12-10T12:00:00Z"
}
```

### `PUT /api/products/{productId}/stock`

Абсолютная установка остатка (инвентаризация).

```json
{
  "onHand": 100,
  "reason": "Stocktake",
  "stockVersion": 7
}
```

- `stockVersion` обязателен; stale → `409 stock_version_conflict`;
- `onHand < reserved` → `409 stock_below_reserved`;
- `reason` обязателен, до 500 символов;
- ответ — обновлённый складской вид.

### `POST /api/products/{productId}/stock/adjustments`

Приход/списание на дельту.

```json
{
  "delta": 10,
  "type": "RESTOCK",
  "reason": "Weekly delivery"
}
```

Заголовок `Idempotency-Key` обязателен. Типы:

- `RESTOCK` — положительная дельта;
- `RETURN` — положительная дельта;
- `DAMAGE` — отрицательная дельта;
- `CORRECTION` — любая ненулевая дельта.

Повтор с тем же ключом и телом возвращает сохранённый результат. Тот же ключ с
другим телом → `409 idempotency_conflict`. Остаток не может уйти ниже `reserved`
или ниже нуля.

## Резервы

### `POST /api/inventory/reservations`

```json
{
  "orderId": "22222222-2222-2222-2222-222222222222",
  "items": [
    { "productId": "44444444-4444-4444-4444-444444444444", "quantity": 2 }
  ]
}
```

- `201` — резерв создан, `200` — идемпотентный повтор;
- дубликаты `productId` агрегируются;
- операция all-or-nothing: если хотя бы одного товара не хватает, не резервируется
  ничего;
- неактивный товар → `409 product_not_available`;
- неизвестный товар → `404 product_not_found`;
- повтор с тем же `orderId`, но другим набором позиций → `409 reservation_conflict`.

Ответ:

```json
{
  "orderId": "22222222-2222-2222-2222-222222222222",
  "status": "ACTIVE",
  "items": [
    { "productId": "44444444-4444-4444-4444-444444444444", "quantity": 2 }
  ],
  "expiresAt": "2026-12-10T13:00:00Z",
  "confirmedLate": false,
  "createdAt": "2026-12-10T12:30:00Z",
  "updatedAt": "2026-12-10T12:30:00Z"
}
```

### `GET /api/inventory/reservations/{orderId}`

Возвращает резерв в любом статусе; неизвестный `orderId` → `404 reservation_not_found`.

### `POST /api/inventory/reservations/{orderId}/confirm`

Идемпотентно подтверждает `ACTIVE`-резерв: `onHand -= quantity`,
`reserved -= quantity`, статус `CONFIRMED`. Повторный вызов возвращает текущий
статус. Для `RELEASED`/`EXPIRED` — `409 reservation_conflict` /
`409 reservation_expired`.

### `POST /api/inventory/reservations/{orderId}/release`

Идемпотентно освобождает `ACTIVE`-резерв: `reserved -= quantity`, статус
`RELEASED`. Для `CONFIRMED` — `409 reservation_conflict`; для уже
`RELEASED`/`EXPIRED` — идемпотентный успех.

## TTL и зависшие резервы

- TTL по умолчанию — 30 минут (`INVENTORY_RESERVATION_TTL`);
- sweeper (`INVENTORY_EXPIRY_SWEEP_INTERVAL`, по умолчанию 30 секунд) переводит
  просроченные `ACTIVE`-резервы в `EXPIRED` и освобождает `reserved`;
- `order-service` при ошибке создания заказа пытается освободить резерв сразу;
- если `SUCCEEDED` пришёл после `EXPIRED`, `product-service` пытается атомарно
  списать `onHand`; при нехватке создаётся `inventory_conflicts` и инкрементится
  метрика. Поздний `SUCCEEDED` после `RELEASED` всегда конфликт.

## Потребитель `payment-results`

`product-service` читает `payment-results` в группе
`product-service-inventory`, дедуплицирует по `eventId` в
`processed_payment_events` и использует `auto-offset-reset=latest` для первого
запуска, чтобы не переигрывать исторические события.

- `SUCCEEDED`: `ACTIVE` → `CONFIRMED`; `EXPIRED` → позднее подтверждение;
  `RELEASED` → конфликт;
- `DECLINED`/`FAILED`/`TIMED_OUT`: `ACTIVE` → `RELEASED`; `EXPIRED`/`RELEASED` — no-op;
  `CONFIRMED` → конфликт;
- бизнес-конфликты сохраняются в `inventory_conflicts` и видны через
  `products_inventory_conflicts_total` / `products_inventory_conflicts_open`;
- невалидный envelope/JSON/статус уходит в `payment-results.inventory.DLT`.

Подробнее о событии — `docs/contracts/payment-results.md`.

## Ошибки

| HTTP | code | Причина |
| --- | --- | --- |
| `400` | `validation_error` | Некорректное тело или параметры |
| `400` | `invalid_idempotency_key` | Нет/невалидный `Idempotency-Key` |
| `404` | `product_not_found` | Товар не найден |
| `404` | `reservation_not_found` | Резерв не найден |
| `409` | `insufficient_stock` | Не хватает остатка; есть `items` |
| `409` | `product_not_available` | Товар неактивен |
| `409` | `stock_version_conflict` | Устаревшая версия склада |
| `409` | `stock_below_reserved` | Остаток ниже резервов |
| `409` | `reservation_conflict` | Конфликт состояния/позиций резерва |
| `409` | `reservation_expired` | Резерв истёк |
| `409` | `idempotency_conflict` | Другой payload с тем же ключом |
| `500` | `stock_not_initialized` | Нет складской строки |
| `500` | `stock_inconsistency` | Нарушен инвариант склада |
