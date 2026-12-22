# Контракт сохранённых карт и merchant-initiated платежей

`payment-service` хранит только ссылки на карту в mock PSP: токен, мандат и
маскированные метаданные. Полный номер карты и CVV в `payment-service` не попадают.

## Привязка карты

### Шаг 1. Токенизация в mock PSP

В браузерном сценарии карта вводится на hosted-странице PSP
`http://localhost:8082/hosted` (см. [external-services.md](external-services.md));
mock PSP требует 3DS-подтверждение при привязке любой карты, страница сама
проводит его и возвращает приложению `paymentMethodId`, который затем передаётся
в BFF и `payment-service`. Сырые PAN/CVV в Java-сервисы не попадают.

Для серверных/интеграционных сценариев доступен внутренний API:

```text
POST http://localhost:8082/v1/payment_methods
Authorization: Bearer local-dev-token
Idempotency-Key: setup:<uuid>
```

Тело и ответы описаны в [external-services.md](external-services.md).

### Шаг 2. Регистрация токена в payment-service

```text
POST http://localhost:8081/api/payment-methods
Idempotency-Key: setup:<customerId>:<uuid>
Content-Type: application/json
```

```json
{
  "customerId": "33333333-3333-3333-3333-333333333333",
  "providerPaymentMethodId": "pm_6f6c...",
  "mandate": {
    "type": "UNSCHEDULED",
    "termsVersion": "2026-12"
  }
}
```

`payment-service` сам запрашивает `GET /v1/payment_methods/{id}` у mock PSP,
проверяет статус и сохраняет:

- `payment_methods` — токен, бренд, last4, expiry, fingerprint, статус;
- `payment_mandates` — тип мандата, согласие, network transaction id, статус.

Неизвестный токен mock PSP возвращает `404 payment_method_not_found`;
`payment-service` трактует его как permanent-ошибку binding.

Сейчас поддерживается только `UNSCHEDULED`; `RECURRING` и `INSTALLMENT` отклоняются.
Если заданы `maxAmountMinor`/`currency`, они проверяются при binding и перед каждым
списанием. Для одного token повтор с изменёнными условиями согласия возвращает конфликт;
нужен новый token. Просроченная карта (`expMonth`/`expYear` в UTC) отклоняется при
binding/confirm и до вызова PSP при списании; mock PSP также отвечает
`400 card_expired` на confirm/charge просроченной сохранённой карты.

Если PSP сразу вернул `ACTIVE` (например, stub-адаптер в тестах или карта уже
подтверждена на hosted-странице PSP), endpoint отвечает `201`:

```json
{
  "id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
  "customerId": "33333333-3333-3333-3333-333333333333",
  "brand": "visa",
  "last4": "4242",
  "expMonth": 12,
  "expYear": 2030,
  "status": "ACTIVE",
  "mandateId": "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb",
  "nextAction": null,
  "isDefault": true,
  "createdAt": "2026-12-04T12:00:00Z",
  "revokedAt": null
}
```

Первая активная карта клиента становится `isDefault=true`; у остальных карт
`isDefault=false`. `revokedAt` заполняется после отзыва.

Если PSP вернул `REQUIRES_ACTION` (mock `payment-gateway` делает так при создании
способа оплаты для любой карты), тот же endpoint отвечает `201`:

```json
{
  "id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
  "status": "PENDING_3DS",
  "nextAction": {
    "type": "CONFIRM_3DS",
    "challengeId": "ch_6f6c..."
  }
}
```

### Шаг 3. Подтверждение 3DS

```text
POST http://localhost:8081/api/payment-methods/{id}/confirm?customerId=<uuid>
Content-Type: application/json
```

```json
{
  "challengeId": "ch_6f6c..."
}
```

Для mock-3DS требуется именно `challengeId` из `nextAction`; подтверждение
обязательно для любой карты. Пустой или чужой challenge не активирует карту. Это
явная симуляция прохождения challenge, а не реальная аутентификация в PSP.

`payment-service` вызывает mock PSP `POST /v1/payment_methods/{providerId}/confirm`,
переводит карту и мандат в `ACTIVE` и возвращает masked-ответ. Повторный confirm
идемпотентен.

## Чтение карт

```text
GET /api/payment-methods?customerId=<uuid>
GET /api/payment-methods/{id}?customerId=<uuid>
```

Возвращаются только внутренний UUID, `brand`, `last4`, expiry, статус, мандат,
`isDefault`, `createdAt` и `revokedAt`; PSP-токен наружу не отдаётся.

## Default-карта и отзыв

```text
POST /api/payment-methods/{id}/default?customerId=<uuid>
DELETE /api/payment-methods/{id}?customerId=<uuid>
```

- Default можно выбрать только для карты в статусе `ACTIVE`; прошлый default
  снимается в той же транзакции. Повтор для уже-default карты идемпотентен.
  Неактивная карта → `409 payment_method_state_conflict`, неизвестная/чужая →
  `404 not_found`.
- `DELETE` переводит карту в `REVOKED`, выставляет `revoked_at = now()` и отзывает
  mandate (`ACTIVE`/`PENDING` → `REVOKED`). Если отозвана default-карта, default
  назначается другой активной карте клиента (самая ранняя по `created_at`, `id`),
  если она есть. Повторный отзыв идемпотентен (`204`). Отозвать можно `ACTIVE` или
  `PENDING` карту; `EXPIRED`/`FAILED` → `409 payment_method_state_conflict`.
- Mock PSP не имеет revoke API: отзыв локальный, после него новые заказы с этой
  картой не пройдут проверку `ACTIVE` и завершатся `PaymentFailed`.

## Оплата заказа

`order-service` принимает явный `paymentMethodId`:

```json
{
  "customerId": "33333333-3333-3333-3333-333333333333",
  "paymentMethodId": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
  "currency": "USD",
  "items": [
    {
      "productId": "44444444-4444-4444-4444-444444444444",
      "quantity": 2
    }
  ]
}
```

`productName` and `unitPrice` are resolved by `order-service` through
`product-service` (`POST /api/products/lookup`); values supplied by the client are not
authoritative. See [product-catalog.md](product-catalog.md).

`OrderCreated` содержит `payload.paymentMethodId`. `payment-service`:

1. проверяет, что карта принадлежит клиенту и имеет статус `ACTIVE`;
2. проверяет активный мандат;
3. создаёт `payments` с `payment_method_id`, `payment_method_token`, `mandate_id`
   и `network_transaction_id`;
4. worker вызывает mock PSP `POST /v1/charges` с MIT-полями:
   `initiator=MERCHANT`, `reason=UNSCHEDULED`, `usage=SUBSEQUENT`;
5. сохраняет `gateway_reference`, `gateway_payment_id`, `authorization_code`,
   `decline_code`, `network_transaction_id`, `card_brand`, `card_last4`.

Если карта не найдена, не активна, просрочена, принадлежит другому клиенту или
мандат не активен/не подходит — PSP не вызывается, а `payment-service` публикует
подтверждённый `PaymentFailed`. При неоднозначном ответе шлюза платёж остаётся на
сверке, а заказ — `PENDING` до подтверждённого результата. На повторных попытках
(`attemptCount > 1`) сначала выполняется read-only lookup; только при подтверждённом
`NOT_FOUND` проверяются способ оплаты/мандат и делается новое списание.

## Ограничения

- Одна default-карта на клиента (`isDefault=true` только у одной `ACTIVE`-карты
  при наличии активных карт); default переключается и карта отзывается через API
  выше. Операции привязки, подтверждения, смены default и отзыва для одного
  клиента сериализуются транзакционной блокировкой по `customer_id`, а смена
  default проверяет результат условных UPDATE: параллельные запросы не оставляют
  активные карты без default и не теряют смену default.
- Auto-capture; отдельного capture/refund API нет.
- 3DS подтверждается через `payment-service`, а не напрямую в PSP/webhook.
- Полный PAN, CVV, track data и PIN не хранятся ни в `payment-service`, ни в
  JSON-хранилище mock PSP.
