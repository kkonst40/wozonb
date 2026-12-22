# Контракт событий принятия и доставки уведомления

`notification-service` публикует результат доставки уведомления в Kafka-топик
`notification-events`. Потребителей в текущем workspace нет; события предназначены для
аудита, аналитики и будущих интеграций.

## Kafka record

- **Topic:** `notification-events` (настраивается через
  `app.kafka.topics.notification-events`, env `NOTIFICATION_EVENTS_TOPIC`).
- **Key:** UUID заказа (`orderId`) в виде строки.
- **Value:** JSON в формате camelCase.
- **Доставка:** at-least-once. Событие сохраняется в `notification_outbox` в одной
  транзакции с изменением статуса уведомления, публикуется отдельным шагом.
  Переход статуса защищён fencing-токеном попытки (`attempt_count`): worker с
  устаревшим claim не меняет статус и не публикует `NotificationAccepted`,
  `NotificationSent` или `NotificationFailed`.
- **Идемпотентность:** consumer должен дедуплицировать по `eventId`.

## `NotificationAccepted`

`NotificationAccepted` означает, что provider принял запрос или поставил его в очередь.
Это не подтверждение доставки. Текущий Go mock только сохраняет запрос и возвращает
`202 ACCEPTED`, поэтому он публикует только это событие.

## Пример: принято провайдером

```json
{
  "eventId": "cccccccc-cccc-cccc-cccc-cccccccccccc",
  "eventType": "NotificationAccepted",
  "notificationId": "dddddddd-dddd-dddd-dddd-dddddddddddd",
  "orderId": "22222222-2222-2222-2222-222222222222",
  "customerId": "33333333-3333-3333-3333-333333333333",
  "type": "PAYMENT_SUCCEEDED",
  "channel": "EMAIL",
  "recipient": "customer-33333333-3333-3333-3333-333333333333@example.com",
  "status": "ACCEPTED",
  "failureReason": null,
  "occurredAt": "2026-11-28T16:56:00Z"
}
```

## `NotificationSent`: подтверждённая доставка

```json
{
  "eventId": "88888888-8888-8888-8888-888888888888",
  "eventType": "NotificationSent",
  "notificationId": "99999999-9999-9999-9999-999999999999",
  "orderId": "22222222-2222-2222-2222-222222222222",
  "customerId": "33333333-3333-3333-3333-333333333333",
  "type": "PAYMENT_SUCCEEDED",
  "channel": "EMAIL",
  "recipient": "customer-33333333-3333-3333-3333-333333333333@example.com",
  "status": "SENT",
  "failureReason": null,
  "occurredAt": "2026-11-28T16:56:00Z"
}
```

## Пример: доставка не удалась

```json
{
  "eventId": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
  "eventType": "NotificationFailed",
  "notificationId": "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb",
  "orderId": "22222222-2222-2222-2222-222222222222",
  "customerId": "33333333-3333-3333-3333-333333333333",
  "type": "PAYMENT_FAILED",
  "channel": "EMAIL",
  "recipient": "customer-33333333-3333-3333-3333-333333333333@example.com",
  "status": "FAILED",
  "failureReason": "Provider unavailable",
  "occurredAt": "2026-11-28T16:57:00Z"
}
```

## Поля

| Поле | Тип | Описание |
| --- | --- | --- |
| `eventId` | UUID | Идентификатор события; ключ дедупликации. |
| `eventType` | string | `NotificationAccepted`, `NotificationSent` или `NotificationFailed`. |
| `notificationId` | UUID | Идентификатор уведомления в `notification-service`. |
| `orderId` | UUID | Идентификатор заказа; ключ Kafka record. |
| `customerId` | UUID \| null | Идентификатор клиента, если он был известен на момент создания уведомления. |
| `type` | string | `ORDER_CREATED`, `PAYMENT_SUCCEEDED`, `PAYMENT_FAILED` или `PAYMENT_TIMED_OUT`. |
| `channel` | string | Канал доставки; сейчас всегда `EMAIL`. |
| `recipient` | string | Адрес получателя. В compose резолвится через Java `customer-service`; в stub-режиме — синтетический e-mail `customer-<id>@example.com`. |
| `status` | string | `ACCEPTED`, `SENT` или `FAILED`. `ACCEPTED` не означает доставку. |
| `failureReason` | string \| null | Причина ошибки доставки, если `status = FAILED`. |
| `occurredAt` | string | Время результата, ISO-8601 UTC. |

## Совместимость

Новые поля добавляются только как опциональные. Существующие поля не переименовываются
и не удаляются без выпуска новой версии контракта. `notification-service` хранит
собственную копию DTO; фикстуры `notification-accepted.json`, `notification-sent.json`
и `notification-failed.json` в `src/test/resources/contracts` проверяют сериализацию.
