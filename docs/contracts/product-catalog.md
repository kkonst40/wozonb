# Контракт `product-service`

`product-service` — источник данных о товарах и остатках для `order-service`.
Сервис хранит товары и склад в PostgreSQL, а при создании товара синхронно
проверяет существование продавца в `seller-service`
(`GET /v1/sellers/{sellerId}` с сервисным Bearer-токеном).
Складские операции и резервы описаны в `docs/contracts/inventory.md`.

- Транспорт: HTTP/1.1, JSON в camelCase.
- Аутентификация: в текущей локальной конфигурации отсутствует.
- Ошибки: `ProblemDetail` с дополнительным полем `code`.
- Порт compose: `8086`, внутри сети — `product-service:8080`.

## Модель товара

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
  "availableQuantity": 999998,
  "lowStockThreshold": 10,
  "lowStock": false,
  "stockVersion": 2,
  "version": 0,
  "createdAt": "2026-12-08T12:00:00Z",
  "updatedAt": "2026-12-08T12:00:00Z"
}
```

Правила:

- `sku` уникален глобально, состоит из `A-Z`, `0-9`, `_`, `-`, начинается с
  буквы или цифры;
- `sku` нельзя изменить после создания;
- `sellerId` обязателен, задаётся при создании и не меняется через `PUT`; при
  создании товара существование продавца проверяется в `seller-service`
  (`404 seller_not_found`, если продавец не найден);
- `name` не пустой, до 255 символов;
- `description` опционален, до 2000 символов;
- `unitPrice` больше 0, не больше 2 знаков после запятой;
- `currency` — три заглавные буквы;
- `active` управляет доступностью товара для новых заказов;
- `availableQuantity` — сколько можно продать сейчас: `onHand - reserved`;
- `lowStockThreshold` опционален; `lowStock = availableQuantity <= lowStockThreshold`,
  если порог задан;
- `stockVersion` — версия складской строки, отдельная от `version` карточки;
- `version` используется для оптимистичной блокировки при обновлении карточки.

## Чтение

### `GET /api/products/{productId}`

Возвращает товар, включая неактивный. Неизвестный id — `404 product_not_found`.

### `POST /api/products/lookup`

Пакетное чтение для `order-service` и BFF (обогащение корзины).

Запрос:

```json
{
  "productIds": [
    "44444444-4444-4444-4444-444444444444",
    "55555555-5555-5555-5555-555555555555"
  ]
}
```

Ответ `200`:

```json
{
  "items": [
    {
      "id": "44444444-4444-4444-4444-444444444444",
      "sku": "COFFEE",
      "sellerId": "77777777-7777-4777-8777-777777777777",
      "name": "Coffee",
      "description": "Roasted coffee beans",
      "unitPrice": 21.25,
      "currency": "USD",
      "active": true,
      "availableQuantity": 999998,
      "lowStockThreshold": 10,
      "lowStock": false,
      "stockVersion": 2,
      "version": 0,
      "createdAt": "2026-12-08T12:00:00Z",
      "updatedAt": "2026-12-08T12:00:00Z"
    }
  ]
}
```

- принимается от 1 до 200 id;
- отсутствующие товары просто не попадают в `items`;
- неактивные товары попадают в ответ с `active=false`;
- `order-service` сам решает, что делать с отсутствующим или неактивным товаром;
- `availableQuantity` носит справочный характер: окончательное решение принимает
  резерв (`POST /api/inventory/reservations`).

### `GET /api/products?page=0&size=20&active=true&sellerId=...&q=...&sort=createdAt&direction=desc`

Пагинированный список для витрины и админки. `page` от 0, `size` от 1 до 100,
`active`, `sellerId` и `q` опциональны, фильтры комбинируются.

- `q` — регистронезависимый поиск подстроки по `name` или `sku` (trim, максимум
  100 символов; `%` и `_` трактуются буквально);
- `sort` — `createdAt` (по умолчанию), `price` (сортировка по `unitPrice`) или
  `name`;
- `direction` — `asc` или `desc` (по умолчанию `desc`);
- при равенстве значений сортировка детерминированно добирается по `id ASC`.

Некорректные `sort`/`direction`/`q` или пагинация — `400 validation_error`.

```json
{
  "items": [],
  "page": 0,
  "size": 20,
  "totalElements": 0,
  "totalPages": 0
}
```

## Администрирование товара

### `POST /api/products`

```json
{
  "sku": "COFFEE",
  "sellerId": "77777777-7777-4777-8777-777777777777",
  "name": "Coffee",
  "description": "Roasted coffee beans",
  "unitPrice": 21.25,
  "currency": "USD",
  "active": true,
  "initialQuantity": 100,
  "lowStockThreshold": 10
}
```

- `sellerId` обязателен и должен существовать в `seller-service`; проверка
  выполняется до сохранения товара и склада. Если `seller-service` недоступен,
  создание завершается `503 seller_directory_unavailable`; некорректный ответ
  справочника — `502 seller_directory_invalid_response`;
- `active` опционален и по умолчанию `true`;
- `initialQuantity` опционален и по умолчанию `0`;
- `lowStockThreshold` опционален;
- ответ — `201` с товаром и заголовком `Location: /api/products/{id}`;
- повторный `sku` — `409 duplicate_sku` (проверяется до обращения к справочнику).

### `PUT /api/products/{productId}`

Полное обновление карточки. `sku` и `sellerId` не передаются и не меняются.

```json
{
  "name": "Coffee",
  "description": "Roasted coffee beans",
  "unitPrice": 22.00,
  "currency": "USD",
  "active": true,
  "lowStockThreshold": 10,
  "version": 0
}
```

- `lowStockThreshold` можно сбросить в `null`;
- несовпадение `version` — `409 product_version_conflict`;
- изменение остатка через этот endpoint невозможно, для этого есть
  `PUT /api/products/{productId}/stock`;
- для повторной активации достаточно передать `active=true`.

### `DELETE /api/products/{productId}`

Мягкое удаление: выставляет `active=false`, возвращает `204`. Физического
удаления нет. Остаток и активные резервы сохраняются. Неизвестный id —
`404 product_not_found`.

## Склад

Полное описание — `docs/contracts/inventory.md`; кратко:

- `GET /api/products/{productId}/stock` — `onHand`, `reserved`, `available`,
  `lowStockThreshold`, `lowStock`, `stockVersion`, `updatedAt`;
- `PUT /api/products/{productId}/stock` — установка абсолютного остатка, требует
  `stockVersion`;
- `POST /api/products/{productId}/stock/adjustments` — приход/списание на дельту,
  требует `Idempotency-Key`.

## Ошибки

```json
{
  "type": "about:blank",
  "title": "Not Found",
  "status": 404,
  "detail": "Product not found: ...",
  "code": "product_not_found"
}
```

| HTTP | code | Причина |
| --- | --- | --- |
| `400` | `validation_error` | Некорректное тело, параметры или значение |
| `400` | `invalid_idempotency_key` | Нет или невалидный `Idempotency-Key` |
| `404` | `product_not_found` | Товар не найден |
| `404` | `reservation_not_found` | Резерв не найден |
| `404` | `seller_not_found` | Продавец из `sellerId` не найден в `seller-service` при создании товара |
| `502` | `seller_directory_invalid_response` | Некорректный ответ `seller-service` при проверке продавца |
| `503` | `seller_directory_unavailable` | `seller-service` недоступен/таймаут/5xx при создании товара (`Retry-After: 1`) |
| `409` | `duplicate_sku` | SKU уже существует |
| `409` | `product_version_conflict` | Устаревшая версия карточки |
| `409` | `stock_version_conflict` | Устаревшая версия склада |
| `409` | `stock_below_reserved` | Остаток ниже активных резервов |
| `409` | `insufficient_stock` | Недостаточно остатка для резерва |
| `409` | `product_not_available` | Товар неактивен |
| `409` | `reservation_conflict` | Конфликт резерва по `orderId` |
| `409` | `reservation_expired` | Резерв истёк |
| `409` | `idempotency_conflict` | Тот же ключ с другим телом adjust |
| `500` | `stock_not_initialized` | Нарушен инвариант: нет складской строки |
| `500` | `stock_inconsistency` | Нарушен инвариант склада |
| `500` | — | Внутренняя ошибка (стандартный `ProblemDetail`) |

## Использование в `order-service`

`order-service` вызывает `POST /api/products/lookup` через
`HttpProductCatalog`, затем `POST /api/inventory/reservations` через
`HttpInventoryReservationClient`. Список id режется на чанки по 100. Ответ
каталога проверяется строго: id должен быть запрошенным, дубликаты запрещены,
цена/валюта/название валидируются.

Маппинг ошибок в `order-service`:

| Ситуация | HTTP `order-service` | code |
| --- | --- | --- |
| `product-service` недоступен, таймаут, `5xx`, `429` | `503` | `catalog_unavailable` / `inventory_unavailable` |
| Некорректный ответ `product-service` | `502` | `catalog_invalid_response` / `inventory_invalid_response` |
| Товар отсутствует или неактивен | `422` | `invalid_order` |
| Валюта товара не совпадает с валютой заказа | `422` | `invalid_order` |
| Не хватает остатка | `422` | `insufficient_stock` + `items` |
| Конфликт резерва | `409` | `inventory_reservation_conflict` |

## Тестовые фикстуры

Этот набор существует только в интеграционных тестах (`classpath:db/testdata`,
`V4__seed_test_data.sql`); production-миграции демо-данных не содержат, а локальный
стек наполняется скриптом `scripts/seed-demo-data.*`.

| UUID | SKU | Название | Цена | `sellerId` | Остаток |
| --- | --- | --- | --- | --- | --- |
| `44444444-4444-4444-4444-444444444444` | `COFFEE` | Coffee | 21.25 USD | `77777777-7777-4777-8777-777777777777` | 1 000 000 |
| `55555555-5555-5555-5555-555555555555` | `TEA` | Tea | 8.50 USD | `88888888-8888-4888-8888-888888888888` | 1 000 000 |
| `66666666-6666-6666-6666-666666666666` | `TRAVEL-MUG` | Travel mug | 12.00 USD | `99999999-9999-4999-8999-999999999999` | 1 000 000 |
