# Контракт события `OrderCreated`

`order-service` публикует событие в Kafka-топик `order-events`. Потребители —
`payment-service` (создание платежа) и `notification-service` (проекция получателя и
уведомление о создании заказа).

## Kafka record

- **Topic:** `order-events` (настраивается через `app.kafka.topics.order-events`,
  env `ORDERS_KAFKA_TOPIC`).
- **Key:** UUID заказа (`aggregateId` / `payload.id`) в виде строки.
- **Value:** JSON в формате camelCase.
- **Доставка:** at-least-once. Producer пишет событие в `outbox_events` в одной
  транзакции с заказом; публикация выполняется отдельным шагом.
- **Идемпотентность:** consumer дедуплицирует по `eventId` (`inbox_events`,
  `INSERT ... ON CONFLICT DO NOTHING`).

## Пример

```json
{
  "eventId": "11111111-1111-1111-1111-111111111111",
  "eventType": "OrderCreated",
  "aggregateType": "Order",
  "aggregateId": "22222222-2222-2222-2222-222222222222",
  "createdAt": "2026-11-28T12:00:00Z",
  "payload": {
    "id": "22222222-2222-2222-2222-222222222222",
    "customerId": "33333333-3333-3333-3333-333333333333",
    "paymentMethodId": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
    "status": "PENDING",
    "currency": "USD",
    "totalAmount": 42.50,
    "createdAt": "2026-11-28T12:00:00Z",
    "items": [
      {
        "lineNumber": 1,
        "productId": "44444444-4444-4444-4444-444444444444",
        "productName": "Coffee",
        "quantity": 2,
        "unitPrice": 21.25
      }
    ]
  }
}
```

## Поля

| Поле | Тип | Описание |
| --- | --- | --- |
| `eventId` | UUID | Идентификатор события; ключ дедупликации. |
| `eventType` | string | Всегда `OrderCreated`. |
| `aggregateType` | string | Всегда `Order`. |
| `aggregateId` | UUID | Идентификатор заказа; совпадает с ключом Kafka record. |
| `createdAt` | string | Время создания события, ISO-8601 UTC. |
| `payload.id` | UUID | Идентификатор заказа. |
| `payload.customerId` | UUID | Идентификатор клиента. |
| `payload.paymentMethodId` | UUID | Сохранённая карта, которой должен быть оплачен заказ. |
| `payload.status` | string | Начальный статус заказа, `PENDING`. |
| `payload.currency` | string | Код валюты, ровно три заглавные буквы. |
| `payload.totalAmount` | number | Сумма заказа. |
| `payload.createdAt` | string | Время создания заказа, ISO-8601 UTC. |
| `payload.items` | array | Позиции заказа. |
| `items[].lineNumber` | number | Номер строки, начиная с 1. |
| `items[].productId` | UUID | Идентификатор товара. |
| `items[].productName` | string | Название товара. |
| `items[].quantity` | number | Количество. |
| `items[].unitPrice` | number | Цена за единицу. |

## Совместимость

Новые поля добавляются только как опциональные. Существующие поля не переименовываются
и не удаляются без выпуска новой версии контракта. `order-service` и `payment-service`
хранят собственные копии DTO; расхождение ловится контрактными фикстурами
`src/test/resources/contracts/order-created.json` в обоих сервисах.
