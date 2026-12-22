# Контракт `cart-service`

Серверная корзина покупателя. Хранит только `customerId`, `productId`,
количество и валюту корзины в PostgreSQL (`cartdb`), без каталога, цен и
Kafka/outbox. Названия, цены, доступность и валюта товара подтягиваются BFF
вживую из `product-service`. Порт приложения — `8080`, в Compose опубликован на
`8088`.

## Аутентификация

Все запросы к `/v1/customers/{customerId}/cart/**` требуют:

```text
Authorization: Bearer local-dev-token
Accept: application/json
```

Значение токена задаётся `CART_SERVICE_TOKEN` (локально `local-dev-token`).
`GET /healthz` и `/actuator/**` открыты. BFF берёт `customerId` только из
подписанной cookie сессии и не принимает его от браузера в клиентских
endpoint'ах корзины.

## Модель корзины

```json
{
  "customerId": "33333333-3333-3333-3333-333333333333",
  "currency": "USD",
  "items": [
    {
      "productId": "44444444-4444-4444-4444-444444444444",
      "quantity": 2,
      "addedAt": "2026-01-01T12:00:00Z",
      "updatedAt": "2026-01-01T12:00:00Z"
    }
  ],
  "totalQuantity": 2,
  "updatedAt": "2026-01-01T12:00:00Z"
}
```

Правила:

- одна валюта на корзину; она фиксируется первым добавлением/заменой/merge и
  должна совпадать с валютой товара из каталога (проверяет BFF);
- `quantity` — целое от `1` до `999` в строке;
- не более `100` различных товаров в корзине;
- пустая корзина не хранится: при удалении последней строки (или `DELETE /`)
  запись корзины удаляется, а ответ содержит `currency: null`, `items: []`,
  `totalQuantity: 0`, `updatedAt: null`;
- чтение корзины согласовано: `GET` и ответы мутаций получают корзину и её
  строки одним снимком; если строк нет (в том числе при параллельном удалении
  последней строки), ответ всегда канонически пустой (`currency: null`,
  `items: []`, `totalQuantity: 0`, `updatedAt: null`);
- `PUT` по отсутствующему товару создаёт строку (upsert); `DELETE` отсутствующего
  товара идемпотентен и возвращает `200`;
- повтор `PUT` с тем же количеством и `merge`, не увеличивающий ни одной строки,
  не меняют корзину: `updatedAt`/TTL не продлеваются, метрика
  `carts.items.changed` не увеличивается, возвращается текущая корзина;
- `merge` идемпотентен: для каждого `productId` сохраняется
  `max(текущее, входящее)`; дубликаты во входящем списке также схлопываются по
  максимуму; пустой список `items` не допускается;
- все мутации возвращают `200` и полную корзину.

## Endpoints

Базовый путь: `/v1/customers/{customerId}/cart`.

| Метод и путь | Тело | Назначение |
| --- | --- | --- |
| `GET /` | — | Текущая корзина; для нового клиента — пустая |
| `POST /items` | `{"productId":"...","quantity":2,"currency":"USD"}` | Добавить quantity к строке товара (создать при отсутствии) |
| `PUT /items/{productId}` | `{"quantity":5,"currency":"USD"}` | Заменить количество (upsert) |
| `DELETE /items/{productId}` | — | Удалить строку (идемпотентно) |
| `DELETE /` | — | Очистить корзину целиком (идемпотентно) |
| `POST /merge` | `{"currency":"USD","items":[{"productId":"...","quantity":2}]}` | Идемпотентно объединить локальную корзину с серверной по `max` |

### `POST /items`

Добавляет `quantity` к существующей строке. Если сумма превышает `999` —
`409 cart_quantity_exceeded`; если новая строка превысит лимит `100` товаров —
`409 cart_item_limit_exceeded`; при другой валюте — `409 cart_currency_conflict`.

### `PUT /items/{productId}`

Устанавливает точное количество. Создаёт строку, если её ещё нет. Лимиты и
конфликт валюты — как у `POST /items`. Если запрошенное количество уже равно
текущему, корзина не изменяется (`updatedAt`/TTL и метрика не обновляются).

### `POST /merge`

Применяет локальную корзину после логина/регистрации. Валюта должна совпадать с
валютой уже существующей корзины; количество по каждому товару — максимум из
серверного и локального. Повторный вызов с тем же телом (или merge, не
увеличивающий существующие количества) не меняет результат, `updatedAt`/TTL и
метрику `carts.items.changed`.

## Ошибки

Формат — `ProblemDetail` (`application/problem+json`) с полем `code`:

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "Cart currency USD does not match product currency EUR",
  "code": "cart_currency_conflict"
}
```

| HTTP | code | Когда |
| --- | --- | --- |
| `400` | `validation_error` | невалидный UUID/тело, `quantity` вне `1..999`, пустой `merge.items`, валюта не из трёх заглавных букв |
| `401` | `unauthorized` | отсутствует или неверный Bearer-токен |
| `409` | `cart_currency_conflict` | валюта операции не совпадает с валютой корзины |
| `409` | `cart_quantity_exceeded` | суммарное количество строки больше `999` |
| `409` | `cart_item_limit_exceeded` | в корзине больше `100` различных товаров |

BFF также проверяет каталог до вызова сервиса: отсутствующий товар —
`404 product_not_found`, неактивный — `409 product_not_available`; эти ошибки
формируются в BFF и в `cart-service` не попадают.

## Данные и миграции

Flyway `V1__create_cart_tables.sql`:

- `carts(customer_id UUID PRIMARY KEY, currency CHAR(3) NOT NULL CHECK (...),
  created_at, updated_at)`;
- `cart_items(customer_id UUID REFERENCES carts ON DELETE CASCADE,
  product_id UUID, quantity INTEGER CHECK (quantity BETWEEN 1 AND 999),
  added_at, updated_at, PRIMARY KEY (customer_id, product_id))`;
- индекс `carts_updated_at_idx` для очистки.

Схема принадлежит Flyway; правки — только новой миграцией.

## Очистка TTL

Корзины без изменений дольше `CART_TTL` (по умолчанию `30d`) удаляются
планировщиком `CartCleanupScheduler` с интервалом `CART_CLEANUP_INTERVAL`
(`1h`) батчами `CART_CLEANUP_BATCH_SIZE` (`200`, максимум `1000`). Кандидаты
выбираются с блокировкой `FOR UPDATE SKIP LOCKED`, а `DELETE` повторно проверяет
`updated_at < cutoff`, поэтому корзина, изменённая параллельно или
заблокированная активной мутацией, не удаляется. Удаление корзины каскадно
удаляет её строки; метрика `carts.expired` увеличивается на число удалённых
корзин. `CART_CLEANUP_ENABLED=false` отключает планировщик.

## Метрики

- `carts.items.changed` → `carts_items_changed_total{action}` — счётчик мутаций,
  `action`: `add`, `set`, `remove`, `clear`, `merge`; увеличивается только при
  фактическом изменении;
- `carts.expired` → `carts_expired_total` — удалённые просроченные корзины;
- стандартные `http.server.requests`, JVM и HikariCP через Actuator.

## Конфигурация

| Env / свойство | Назначение |
| --- | --- |
| `SPRING_DATASOURCE_URL` / `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | PostgreSQL `cartdb` |
| `CART_SERVICE_TOKEN` | ожидаемый Bearer-токен (`local-dev-token`) |
| `CART_TTL` | TTL неактивной корзины (по умолчанию `30d`) |
| `CART_CLEANUP_ENABLED` | включить планировщик очистки (по умолчанию `true`) |
| `CART_CLEANUP_INTERVAL` | интервал очистки (по умолчанию `1h`) |
| `CART_CLEANUP_BATCH_SIZE` | размер батча удаления (`1..1000`, по умолчанию `200`) |
| `OTEL_EXPORTER_OTLP_ENDPOINT` / `OTEL_EXPORTER_OTLP_PROTOCOL` | OpenTelemetry |

Служебные endpoint'ы: `GET /healthz` → `{"status":"ok"}`,
`GET /actuator/health`, `GET /actuator/prometheus`.

## Границы

- `cart-service` не вызывает `product-service`, не хранит цены/названия и не
  знает о заказах; обогащение и проверка каталога — в BFF.
- После нового заказа (`POST /api/orders` → `201`) BFF best-effort очищает серверную
  корзину; идемпотентный повтор (`200`) её не очищает. Контракт `POST /api/orders` не меняется.
- Админских endpoint'ов корзины нет; Kafka/outbox в сервисе отсутствуют.
