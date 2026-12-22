# Контракт read API `payment-service`

Платежи создаются асинхронно из `OrderCreated`; API `/api/payments` доступно
только для чтения. Формат ошибок — как у всего `payment-service`:
`{"error": "code", "message": "..."}`.

## `GET /api/payments/{paymentId}`

Возвращает платёж; неизвестный id — `404` (`error = "not_found"`).

```json
{
  "paymentId": "66666666-6666-6666-6666-666666666666",
  "orderId": "22222222-2222-2222-2222-222222222222",
  "customerId": "33333333-3333-3333-3333-333333333333",
  "status": "SUCCEEDED",
  "amount": 42.50,
  "currency": "USD",
  "paymentMethodId": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
  "cardBrand": "visa",
  "cardLast4": "4242",
  "declineCode": null,
  "lastError": null,
  "gatewayReference": "ch_...",
  "attemptCount": 1,
  "reconciliationAttemptCount": 0,
  "manualRetryCount": 0,
  "manualReconciliationSince": null,
  "createdAt": "2026-11-28T12:00:00Z",
  "completedAt": "2026-11-28T12:00:02Z"
}
```

PSP-токены, `payment_method_token`, provider/mandate-идентификаторы и номера карт
не отдаются.

## `GET /api/payments/by-order/{orderId}`

Платёж по заказу (`order_id` уникален). Пока `OrderCreated` ещё не обработан и
строка платежа не создана — `404` (`error = "not_found"`). BFF в композитном
ответе заказа трактует этот `404` как `payment: null`.

## `GET /api/payments?customerId=&status=&page=0&size=20`

Страничный список платежей, сортировка `createdAt DESC`, при равенстве — `id ASC`.
`customerId` и `status` опциональны; `page >= 0`, `1 <= size <= 100`.

```json
{
  "items": [ { "...": "PaymentResponse" } ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

Некорректный `status` (`PENDING`, `PROCESSING`, `RECONCILIATION_REQUIRED`,
`RECONCILING`, `MANUAL_RECONCILIATION_REQUIRED`, `SUCCEEDED`, `DECLINED`, `FAILED`)
или пагинация — `400 invalid_request`.
