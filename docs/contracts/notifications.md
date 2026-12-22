# Контракт REST API `notification-service`

Уведомления создаются только Kafka-обработчиками (`OrderCreated`, `PaymentResult`),
а HTTP API доступно только для чтения и отметки прочитанности. Повторная доставка
события с тем же `eventId` дедуплицируется в `inbox_events`: дубликат не создаёт
новое уведомление, не обращается в `customer-service` и не уходит в DLT. Базовый
путь — `/api/notifications`, ошибки — plain `ProblemDetail` без поля `code`.

## `GET /api/notifications`

Страничный список уведомлений, сортировка `createdAt DESC` (при равенстве — `id ASC`).
Параметры:

- `customerId` — UUID клиента;
- `orderId` — UUID заказа;
- `type` — `ORDER_CREATED | PAYMENT_SUCCEEDED | PAYMENT_FAILED | PAYMENT_TIMED_OUT`;
- `status` — `PENDING | PROCESSING | ACCEPTED | SENT | FAILED`;
- `unread` — `true` (только `read_at IS NULL`) или `false` (только прочитанные);
- `page >= 0`, `1 <= size <= 100` (по умолчанию `size=20`).

Ответ:

```json
{
  "items": [
    {
      "id": "77777777-7777-4777-8777-777777777777",
      "orderId": "22222222-2222-2222-2222-222222222222",
      "paymentId": null,
      "customerId": "33333333-3333-3333-3333-333333333333",
      "channel": "EMAIL",
      "type": "ORDER_CREATED",
      "recipient": "customer-33333333-3333-3333-3333-333333333333@example.com",
      "subject": "Order 22222222 received",
      "body": "Hello, ...",
      "status": "ACCEPTED",
      "attemptCount": 1,
      "lastError": null,
      "createdAt": "2026-11-28T12:00:00Z",
      "acceptedAt": "2026-11-28T12:00:01Z",
      "sentAt": null,
      "readAt": null
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

`GET /api/notifications?orderId=<uuid>` больше не возвращает плоский массив — все
фильтры, включая `orderId`, работают через страничный ответ.

## `GET /api/notifications/{notificationId}`

Одно уведомление в формате выше; неизвестный id — `404` (plain `ProblemDetail`).

## `POST /api/notifications/{notificationId}/read?customerId=<uuid>`

Отмечает уведомление прочитанным (`read_at`), только если оно принадлежит этому
`customerId`. Идемпотентно; возвращает обновлённый `NotificationResponse`. Если
уведомление не найдено или принадлежит другому клиенту — `404`.

## `POST /api/notifications/read-all?customerId=<uuid>`

Отмечает все непрочитанные уведомления клиента прочитанными:

```json
{"updated": 3}
```

## Ошибки и семантика

- `400` — невалидные UUID/`type`/`status`/пагинация или отсутствует `customerId`
  (plain `ProblemDetail` без `code`);
- `404` — уведомление не найдено (plain `ProblemDetail`);
- `ACCEPTED` по-прежнему означает, что провайдер принял письмо, а не доставку;
  `readAt` — независимая от статуса доставки отметка для in-app ленты.
