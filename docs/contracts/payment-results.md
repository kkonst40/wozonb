# Контракт события `PaymentResult`

`payment-service` публикует результат обработки платежа в Kafka-топик `payment-results`.
Потребители — `order-service` (смена статуса заказа), `notification-service`
(уведомление клиента о результате оплаты) и `product-service` (подтверждение или
освобождение складского резерва).

## Kafka record

- **Topic:** `payment-results` (настраивается через `app.kafka.topics.payment-results`,
  env `PAYMENT_RESULTS_TOPIC`).
- **Key:** UUID заказа (`orderId`) в виде строки.
- **Value:** JSON в формате camelCase.
- **Доставка:** at-least-once. Событие сохраняется в `payment_result_outbox`, публикуется
  отдельным шагом; consumer идемпотентен по `eventId`.
- **Идемпотентность:** `order-service` хранит `processed_payment_events` и игнорирует
  повторный `eventId`; `notification-service` использует `inbox_events` с той же
  семантикой.
- **Конфликты:** если `PaymentResult` противоречит уже терминальному статусу заказа
  (например, `SUCCEEDED` после `CANCELLED`), `order-service` не меняет статус,
  сохраняет конфликт в `payment_conflicts` и публикует алерт. Разрешение конфликта
  доступно только через админский API `order-service` (`docs/contracts/orders.md`):
  фиксирует `resolvedAt`/`resolution`/`resolvedBy`/`notes`, не меняет заказ, платёж
  или склад и не публикует события. Permanent-ошибки (невалидный JSON, неизвестный
  заказ, несовпадение Kafka key с `orderId`, непустого `customerId` с заказом,
  amount/currency mismatch) уходят в `payment-results.DLT`.

## Типы результата

- Успешный платёж — `PaymentSucceeded`, статус `SUCCEEDED`.
- Отказ шлюза — `PaymentFailed`, статус `DECLINED`.
- Подтверждённая постоянная ошибка или сверкой подтверждено отсутствие списания —
  `PaymentFailed`, статус `FAILED`. Неоднозначный timeout/5xx не является
  терминальным отказом и не публикуется как `PaymentFailed`, пока шлюз не подтвердит
  отсутствие операции.
- Исчерпаны автоматические ретраи и автосверка, исход не подтверждён — платёж
  переводится в `MANUAL_RECONCILIATION_REQUIRED`, публикуется `PaymentTimedOut`
  со статусом `TIMED_OUT`. Это единственное событие по такому платежу: outbox
  сохраняет уникальность `payment_id`; последующий ручной разбор меняет статус
  платежа, но не публикует второе событие и не меняет отменённый заказ.

### Успешный платёж

```json
{
  "eventId": "55555555-5555-5555-5555-555555555555",
  "eventType": "PaymentSucceeded",
  "paymentId": "66666666-6666-6666-6666-666666666666",
  "orderId": "22222222-2222-2222-2222-222222222222",
  "customerId": "33333333-3333-3333-3333-333333333333",
  "status": "SUCCEEDED",
  "amount": 42.50,
  "currency": "USD",
  "gatewayReference": "stub-payment:test",
  "failureReason": null,
  "occurredAt": "2026-11-28T16:55:00Z"
}
```

### Отказ шлюза

```json
{
  "eventId": "77777777-7777-7777-7777-777777777777",
  "eventType": "PaymentFailed",
  "paymentId": "66666666-6666-6666-6666-666666666666",
  "orderId": "22222222-2222-2222-2222-222222222222",
  "customerId": "33333333-3333-3333-3333-333333333333",
  "status": "DECLINED",
  "amount": 42.50,
  "currency": "USD",
  "gatewayReference": null,
  "failureReason": "Payment declined by gateway",
  "occurredAt": "2026-11-28T16:55:00Z"
}
```

## Поля

| Поле | Тип | Описание |
| --- | --- | --- |
| `eventId` | UUID | Идентификатор события; ключ дедупликации. |
| `eventType` | string | `PaymentSucceeded`, `PaymentFailed` или `PaymentTimedOut`. |
| `paymentId` | UUID | Идентификатор платежа в `payment-service`. |
| `orderId` | UUID | Идентификатор заказа; ключ Kafka record. |
| `customerId` | UUID \| null | Идентификатор клиента (для уведомлений; может отсутствовать в старых событиях; если задан — должен совпадать с заказом). |
| `status` | string | `SUCCEEDED`, `DECLINED`, `FAILED` или `TIMED_OUT`. |
| `amount` | number | Сумма платежа. |
| `currency` | string | Код валюты, например `USD`. |
| `gatewayReference` | string \| null | Ссылка на операцию в шлюзе, если есть. |
| `failureReason` | string \| null | Причина отказа, если применимо. |
| `occurredAt` | string | Время результата, ISO-8601 UTC. |

## Потребитель `product-service`

`product-service` читает `payment-results` в отдельной consumer group
`product-service-inventory`; первый запуск использует `auto-offset-reset=latest`,
чтобы не переигрывать исторические события, для которых резервов не существует.

- `SUCCEEDED` подтверждает `ACTIVE`-резерв (`onHand -= quantity`,
  `reserved -= quantity`);
- `SUCCEEDED` после `EXPIRED` пытается списать остаток как позднее подтверждение;
  если остатка не хватает, событие считается конфликтом;
- `DECLINED`/`FAILED`/`TIMED_OUT` освобождает `ACTIVE`-резерв;
- повторное событие с тем же `eventId` игнорируется через
  `processed_payment_events`;
- бизнес-конфликты сохраняются в `inventory_conflicts` и не отправляются в DLT;
- невалидный envelope/JSON/статус уходит в `payment-results.inventory.DLT`.

Полная семантика — `docs/contracts/inventory.md`.

## Совместимость

Новые поля добавляются только как опциональные. Существующие поля не переименовываются
и не удаляются без выпуска новой версии контракта. Потребители хранят собственные копии
DTO; контрактные фикстуры `payment-result-succeeded.json` и
`payment-result-declined.json` в `src/test/resources/contracts` проверяют сериализацию
(`payment-service`) и десериализацию (`order-service`, `product-service`).

### Ручная сверка

`MANUAL_RECONCILIATION_REQUIRED` и ручной admin-flow не добавляют новых событий в
`payment-results`. Если до ручного разбора уже опубликовано `PaymentTimedOut`,
последующий `PaymentSucceeded`/`PaymentFailed` в Kafka не публикуется: заказ уже
окончательно `CANCELLED` по `PAYMENT_TIMEOUT`, а поддержка разбирает платёж и
возврат вручную (`LOOKUP_AND_RETRY` после таймаута запрещён).
