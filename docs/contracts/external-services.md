# Контракты внешних Go-сервисов

Два Go-мока из `external-services/` заменяют in-process заглушки Java-сервисов.
Ниже зафиксированы wire-контракты и соответствие Java-адаптерам.

`product-service` и `customer-service` — отдельные Java-сервисы, а не Go-моки;
их контракты описаны в [product-catalog.md](product-catalog.md) и
[customer-service.md](customer-service.md). Серверная корзина — отдельный Java
`cart-service`, контракт: [cart-service.md](cart-service.md).

## Общие правила

- Транспорт: HTTP/1.1, JSON в camelCase.
- Аутентификация: `Authorization: Bearer <token>`; локальный токен —
  `local-dev-token`.
- Для неидемпотентных POST обязателен `Idempotency-Key`.
- `X-Request-Id` опционален; сервисы возвращают его в ответе, если он был передан.
- Ошибки возвращаются в виде
  `{"error":{"code":"...","message":"..."}}`.
- `GET /healthz` не требует авторизации и возвращает `{"status":"ok"}`.

## payment-gateway

Java-адаптер: `payment-service/.../gateway/HttpPaymentGateway.java`.
Порт compose: `8082`, внутри сети — `payment-gateway:8080`.

Шлюз поддерживает токенизированный сценарий: данные карты вводятся только в
`payment-gateway`, Java-сервисы получают `paymentMethodId` и позже выполняют
merchant-initiated charge. Полный PAN и CVV в JSON-хранилище не пишутся.

### Hosted-страница (браузерный сценарий)

`payment-gateway` сам отдаёт минимальную HTML-страницу для ввода карты и
прохождения 3DS — это аналог внешней hosted-страницы PSP. Java BFF и
`payment-service` сырые данные карты не получают: браузер передаёт им только
`paymentMethodId` (`providerPaymentMethodId`).

| Метод и путь | Назначение |
| --- | --- |
| `GET /hosted` (и `GET /`) | HTML-страница привязки карты; query: `customerId` (обязателен), опционально `termsVersion` (по умолчанию `2026-12`), `returnUrl`, `origin` |
| `POST /hosted/api/payment_methods` | Публичная (без Bearer) токенизация для hosted-страницы; требует `Idempotency-Key`, тело как у `POST /v1/payment_methods` |
| `POST /hosted/api/payment_methods/{paymentMethodId}/confirm` | Публичное подтверждение 3DS для hosted-страницы; тело `{"challengeId":"..."}` |

Поток:

1. Приложение открывает hosted-страницу (popup/iframe/redirect) с `customerId`;
2. пользователь вводит карту; страница вызывает `/hosted/api/payment_methods`;
   создание метода всегда возвращает `REQUIRES_ACTION` с `challenge`, после чего
   страница показывает шаг 3DS и вызывает `/hosted/.../confirm`;
3. после `ACTIVE` страница возвращает токен: `window.opener.postMessage` или
   `window.parent.postMessage` с `{type:"psp.payment_method",
   providerPaymentMethodId, status}` (targetOrigin из `origin` или `*`), либо
   редирект на `returnUrl?providerPaymentMethodId=...&status=ACTIVE`, либо
   показывает токен на странице;
4. приложение отправляет `providerPaymentMethodId` в BFF `POST /api/payment-methods`.

Публичные hosted-endpoint'ы возвращают только безопасные поля:
`paymentMethodId`, `status`, `challenge.challengeId` (пока метод ждёт 3DS) и
masked `card {brand, last4, expMonth, expYear}`. Внутренние `customerId`,
`mandateId`, `networkTransactionId`, `fingerprint` и `requestHash` в ответ не
входят; `Authorization` для hosted-маршрутов не нужен (они same-origin со
страницей PSP). Внутренние `/v1/*` endpoint'ы ниже по-прежнему требуют Bearer и
используются `payment-service`/тестами.

### `POST /v1/payment_methods`

Заголовки:

```text
Authorization: Bearer local-dev-token
Idempotency-Key: setup:<uuid>
Content-Type: application/json
```

Тело:

```json
{
  "customerId": "33333333-3333-3333-3333-333333333333",
  "card": {
    "number": "4242424242424242",
    "expMonth": 12,
    "expYear": 2030,
    "cvv": "123",
    "holder": "JOHN DOE"
  },
  "mandate": {
    "type": "UNSCHEDULED",
    "termsVersion": "2026-12"
  }
}
```

Создание способа оплаты для любой карты возвращает `202` со статусом
`REQUIRES_ACTION`, объектом `challenge` и без `mandateId`/`networkTransactionId`:

```json
{
  "paymentMethodId": "pm_6f6c...",
  "customerId": "33333333-3333-3333-3333-333333333333",
  "mandateType": "UNSCHEDULED",
  "termsVersion": "2026-12",
  "status": "REQUIRES_ACTION",
  "challenge": {
    "challengeId": "ch_6f6c...",
    "expiresAt": "2026-12-04T12:10:00Z"
  },
  "card": {
    "brand": "visa",
    "last4": "4242",
    "expMonth": 12,
    "expYear": 2030,
    "fingerprint": "fp_..."
  },
  "createdAt": "2026-12-04T12:00:00Z"
}
```

3DS-подтверждение обязательно для любой карты. Mock требует ровно выданный,
неистёкший `challengeId`; пустой или неверный challenge не активирует карту, а
charge по неподтверждённому методу возвращает `400 payment_method_not_active`.
Просроченная карта (`expMonth`/`expYear` в UTC) отклоняется с `400 card_expired`
при создании способа оплаты, confirm и charge. Это имитация прохождения challenge,
не реальная PSP-аутентификация.

Подтверждение:

```text
POST /v1/payment_methods/{paymentMethodId}/confirm
```

```json
{
  "challengeId": "ch_6f6c..."
}
```

После confirm возвращается `ACTIVE` с `mandateId` и `networkTransactionId`.
Неизвестный `paymentMethodId` даёт `404 payment_method_not_found`; пустой,
неверный или просроченный `challengeId` — `400 validation_error`.

`GET /v1/payment_methods/{paymentMethodId}` возвращает текущий статус и masked card.
Для неизвестного `paymentMethodId` возвращается `404 payment_method_not_found`;
Java-адаптер трактует этот ответ как `PermanentPaymentGatewayException`.

### `POST /v1/charges`

Заголовки:

```text
Authorization: Bearer local-dev-token
Idempotency-Key: payment:<eventId>
Content-Type: application/json
```

Тело MIT-списания:

```json
{
  "paymentId": "11111111-1111-1111-1111-111111111111",
  "orderId": "22222222-2222-2222-2222-222222222222",
  "customerId": "33333333-3333-3333-3333-333333333333",
  "paymentMethodId": "pm_6f6c...",
  "mandateId": "mandate_6f6c...",
  "amount": 42.50,
  "currency": "USD",
  "capture": true,
  "initiator": "MERCHANT",
  "storedCredential": {
    "reason": "UNSCHEDULED",
    "usage": "SUBSEQUENT",
    "previousTransactionId": "nti_6f6c..."
  }
}
```

Успешный ответ `200`:

```json
{
  "status": "APPROVED",
  "gatewayReference": "ch_6f6c...",
  "gatewayPaymentId": "pay_6f6c...",
  "authorizationCode": "A1B2C3",
  "networkTransactionId": "nti_9a8b...",
  "card": {
    "brand": "visa",
    "last4": "4242"
  },
  "threeDSecureStatus": "NOT_REQUIRED"
}
```

Отказ баланса — тоже `200`, но со статусом `DECLINED`:

```json
{
  "status": "DECLINED",
  "gatewayReference": "ch_6f6c...",
  "error": {
    "code": "insufficient_funds",
    "message": "Insufficient balance"
  }
}
```

Ошибки `POST /v1/charges`:

| HTTP | code | Java-исключение |
| --- | --- | --- |
| `400` | `validation_error` | `PermanentPaymentGatewayException` |
| `400` | `invalid_request` | `PermanentPaymentGatewayException` |
| `400` | `missing_idempotency_key` | `PermanentPaymentGatewayException` |
| `400` | `invalid_payment_method` | `PermanentPaymentGatewayException` |
| `400` | `payment_method_customer_mismatch` | `PermanentPaymentGatewayException` |
| `400` | `payment_method_not_active` | `PermanentPaymentGatewayException` |
| `400` | `invalid_mandate` | `PermanentPaymentGatewayException` |
| `400` | `invalid_stored_credential` | `PermanentPaymentGatewayException` |
| `400` | `card_expired` | `PermanentPaymentGatewayException` |
| `401` | `unauthorized` | `TransientPaymentGatewayException` |
| `3xx`, `403`, `404`, `405` | инфраструктурный ответ | `TransientPaymentGatewayException` |
| `409` | `idempotency_conflict` | `UnknownPaymentOutcomeException` |
| `503` | `gateway_unavailable` | `TransientPaymentGatewayException` |
| `500` | `internal_error` | `TransientPaymentGatewayException` |

Для `POST /v1/charges` адаптер считает `401`/`403`/`404`/`405`/`3xx` и прочие
инфраструктурные/конфигурационные ответы временными (retry), а не отказом карты;
`400`/`422` с бизнес-кодом PSP — постоянным отказом. Для `GET`/`confirm` неизвестный
`paymentMethodId` по-прежнему `404 payment_method_not_found`
(`PermanentPaymentGatewayException`).

`GET /v1/payment_methods/{id}` и `POST /v1/payment_methods/{id}/confirm` для
неизвестного id возвращают `404 payment_method_not_found` (не `400`). Для
`POST /v1/charges` неизвестный токен по-прежнему возвращает
`400 invalid_payment_method`.

3DS-подтверждение при привязке требуется для карты с любым номером; тестовые
номера различаются только результатом списания:

| Номер | Поведение |
| --- | --- |
| `4242424242424242` | Visa: binding REQUIRES_ACTION → confirm ACTIVE, charge APPROVED |
| `5555555555554444` | Mastercard: binding REQUIRES_ACTION → confirm ACTIVE, charge APPROVED |
| `4000000000000002` | Visa: binding REQUIRES_ACTION → confirm ACTIVE, charge DECLINED (`insufficient_funds`) |

В локальном Compose случайные ставки отказов отключены
(`INSUFFICIENT_BALANCE_RATE=0`, `GATEWAY_FAILURE_RATE=0`), поэтому результат
детерминирован тестовой картой. Их можно включить env-переменными для проверки
retry/reconciliation.

`APPROVED`/`DECLINED` мапятся в `PaymentGatewayResult.Status` и далее в
`PaymentStatus.SUCCEEDED`/`DECLINED`. Java-адаптер требует непустой
`gatewayReference` для `APPROVED`.

Go mock требует `amount > 0`, непустые `paymentId`/`orderId`/`customerId`/
`paymentMethodId`/`mandateId`, проверяет владельца token, соответствие
`storedCredential.reason` сохранённому типу мандата, а для
`initiator=MERCHANT` — `storedCredential.usage=SUBSEQUENT` и непустой
`previousTransactionId`, совпадающий с network transaction id метода.
Сейчас поддерживается только `UNSCHEDULED`.

### `GET /v1/charges/lookup?idempotencyKey=<key>`

Read-only сверка результата по прежнему idempotency key. `200` возвращает исходный
`APPROVED`/`DECLINED`; `404 charge_not_found` означает, что mock не записал charge.
Endpoint не инициирует списание.

## notification-provider

Java-адаптер: `notification-service/.../gateway/HttpNotificationGateway.java`.
Порт compose: `8084`, внутри сети — `notification-provider:8080`.

### `POST /v1/notifications`

Заголовки те же, `Idempotency-Key: notification:<notificationId>`.

Тело:

```json
{
  "notificationId": "33333333-3333-3333-3333-333333333333",
  "orderId": "22222222-2222-2222-2222-222222222222",
  "customerId": "44444444-4444-4444-4444-444444444444",
  "channel": "EMAIL",
  "type": "ORDER_CREATED",
  "recipient": "customer-44444444-4444-4444-4444-444444444444@example.com",
  "subject": "Order received",
  "body": "Hello"
}
```

Ответ `202`:

```json
{
  "notificationId": "33333333-3333-3333-3333-333333333333",
  "status": "ACCEPTED"
}
```

`202 ACCEPTED` означает только, что mock сохранил уведомление в JSON-файле; он не
доставляет email. `notification-service` сохраняет статус `ACCEPTED`. `NotificationSent`
допустим только после явного подтверждения доставки.

Ограничения Go-сервиса: `channel` только `EMAIL`, `type` — `ORDER_CREATED`,
`PAYMENT_SUCCEEDED`, `PAYMENT_FAILED` или `PAYMENT_TIMED_OUT`; `recipient`, `subject`, `body` непустые.

Ошибки:

| HTTP | code | Java-исключение |
| --- | --- | --- |
| `400` | `validation_error` | `PermanentNotificationException` |
| `409` | `idempotency_conflict` | `PermanentNotificationException` |
| `5xx` | `internal_error` | `TransientNotificationException` |

Java-адаптер считает успехом `200`, `202` и `204`.

## Конфигурация в compose

| Java-сервис | Env | Значение |
| --- | --- | --- |
| `payment-service` | `PAYMENT_GATEWAY_MODE` | `http` |
| `payment-service` | `PAYMENT_GATEWAY_URL` | `http://payment-gateway:8080` |
| `notification-service` | `NOTIFICATION_GATEWAY_MODE` | `http` |
| `notification-service` | `NOTIFICATION_GATEWAY_URL` | `http://notification-provider:8080` |

В тестах и при запуске без Go-стека используются `stub`-адаптеры; в `application.yaml`
по умолчанию включён `http`-режим. Wire-формат Java-адаптеров проверяется unit-тестами
`HttpPaymentGatewayTest` и `HttpNotificationGatewayTest`.
