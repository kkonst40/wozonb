# Наблюдаемость: Prometheus и Grafana

Java-сервисы (`order-service`, `payment-service`, `notification-service`,
`product-service`, `seller-service`, `customer-service`, `cart-service`, `media-service`, `bff`)
отдают метрики Micrometer по `/actuator/prometheus`. Prometheus работает по pull-модели и
скрейпит девять target'ов каждые 15 секунд. Go-моки (`payment-gateway`,
`notification-provider`) метрик не отдают, только `GET /healthz`.

```text
order-service / payment-service / notification-service / product-service / seller-service / customer-service / cart-service / media-service / bff
        │  GET /actuator/prometheus
        ▼
   Prometheus (http://localhost:9090)
        │
        ├── PromQL / alerts
        ├── Grafana: Prometheus Services datasource
        ├── Grafana: Order, Payment, Notification, Product, Seller, Customer, Cart, Media & BFF Services dashboard
        └── Grafana: JVM / RED dashboards from otel-lgtm
```

## Endpoint-ы

| Сервис | Внутри compose | Снаружи |
| --- | --- | --- |
| `order-service` | `http://order-service:8080/actuator/prometheus` | `http://localhost:8080/actuator/prometheus` |
| `payment-service` | `http://payment-service:8080/actuator/prometheus` | `http://localhost:8081/actuator/prometheus` |
| `notification-service` | `http://notification-service:8080/actuator/prometheus` | `http://localhost:8083/actuator/prometheus` |
| `product-service` | `http://product-service:8080/actuator/prometheus` | `http://localhost:8086/actuator/prometheus` |
| `seller-service` | `http://seller-service:8080/actuator/prometheus` | `http://localhost:8089/actuator/prometheus` |
| `customer-service` | `http://customer-service:8080/actuator/prometheus` | `http://localhost:8085/actuator/prometheus` |
| `cart-service` | `http://cart-service:8080/actuator/prometheus` | `http://localhost:8088/actuator/prometheus` |
| `media-service` | `http://media-service:8080/actuator/prometheus` | `http://localhost:8090/actuator/prometheus` |
| `bff` | `http://bff:8080/actuator/prometheus` | `http://localhost:8087/actuator/prometheus` |
| `payment-gateway` | `http://payment-gateway:8080/healthz` | `http://localhost:8082/healthz` |
| `notification-provider` | `http://notification-provider:8080/healthz` | `http://localhost:8084/healthz` |
| Prometheus | `http://prometheus:9090` | `http://localhost:9090` |
| Grafana | — | `http://localhost:3000` |

`seller-service`, `customer-service`, `cart-service` и `bff` дополнительно отдают совместимый
`GET /healthz` → `{"status":"ok"}` (используется healthcheck в Compose).

Actuator настроен в `application.yaml` всех Java-сервисов:

- `management.endpoints.web.exposure.include: health,info,prometheus`;
- `management.endpoint.health.probes.enabled: true`;
- общий тег `application: <spring.application.name>`;
- гистограммы и SLO для `http.server.requests`.

Prometheus-конфигурация: `docker/prometheus/prometheus.yml`.
Правила алертов: `docker/prometheus/alerts.yml`.
Dashboard: `docker/grafana/dashboards/order-payment-overview.json` — сервисы
в одном дашборде `Order, Payment, Notification, Product, Seller, Customer, Cart, Media & BFF Services`.
Provisioning Grafana: `docker/grafana/provisioning/`.

## Именование

В коде используются Micrometer-имена с точками, Prometheus добавляет стандартные
суффиксы:

- Counter → `_total`;
- Timer → `_seconds`;
- Gauge → без суффикса;
- базовые единицы — секунды, байты, штуки.

Префиксы `orders_`, `payments_`, `notifications_`, `products_`, `customers_`,
`sellers_`, `carts_`, `bff_` и `media_` обязательны для бизнес-метрик.

### Особенность суффикса `_created`

Micrometer 1.18 использует `prometheus-metrics` 1.10, который считает `_created`
зарезервированным суффиксом и срезает его. Поэтому Micrometer-счётчики
`orders.created`, `payments.created`, `notifications.created`, `customers.created` и
`sellers.created` в `actuator/prometheus` экспортируются как `orders_total`,
`payments_total`, `notifications_total`, `customers_total` и `sellers_total`, а не
как `orders_created_total` / `payments_created_total` / `notifications_created_total` /
`customers_created_total` / `sellers_created_total` из исходного плана.

Чтобы сохранить канонические имена для дашбордов и алертов, в
`docker/prometheus/alerts.yml` добавлены recording rules:

```yaml
- record: orders_created_total
  expr: orders_total
- record: payments_created_total
  expr: payments_total
- record: notifications_created_total
  expr: notifications_total
- record: customers_created_total
  expr: customers_total
- record: sellers_created_total
  expr: sellers_total
```

В Prometheus (после evaluation interval) доступны оба имени: техническое
`orders_total`/`payments_total`/`notifications_total`/`customers_total`/`sellers_total` и
каноническое `orders_created_total`/`payments_created_total`/
`notifications_created_total`/`customers_created_total`/`sellers_created_total`. Дашборд и алерты используют
канонические имена.

## Built-in метрики

Появляются автоматически:

| Micrometer | Prometheus | Что показывает |
| --- | --- | --- |
| `http.server.requests` | `http_server_requests_seconds_*` | RPS, latency, статусы HTTP |
| `jvm.memory.used` | `jvm_memory_used_bytes` | heap/non-heap |
| `jvm.memory.max` | `jvm_memory_max_bytes` | максимум памяти |
| `jvm.gc.pause` | `jvm_gc_pause_seconds_*` | паузы GC |
| `jvm.threads.live` | `jvm_threads_live_threads` | живые потоки |
| `process.cpu.usage` | `process_cpu_usage` | CPU процесса |
| `system.cpu.usage` | `system_cpu_usage` | CPU системы |
| `hikaricp.connections.active` | `hikaricp_connections_active` | активные соединения |
| `hikaricp.connections.idle` | `hikaricp_connections_idle` | свободные соединения |
| `hikaricp.connections.pending` | `hikaricp_connections_pending` | ожидающие соединения |
| `hikaricp.connections.max` | `hikaricp_connections_max` | максимум пула |
| `kafka.consumer.*` | `kafka_consumer_*` | consumer-метрики Kafka-клиента |
| `kafka.producer.*` | `kafka_producer_*` | producer-метрики (появляются после первой отправки) |
| `spring.kafka.listener.*` | `spring_kafka_listener_*` | listener-контейнеры |
| `spring.kafka.template.*` | `spring_kafka_template_*` | `KafkaTemplate` |

Фактические Kafka-метрики, проверенные на этом стеке:
`kafka_consumer_fetch_manager_records_lag_max`,
`kafka_consumer_fetch_manager_records_consumed_total`,
`kafka_consumer_coordinator_*`, `spring_kafka_listener_seconds_*`,
`spring_kafka_container_start_count_total`.

## `order-service`: кастомные метрики

| Micrometer | Prometheus | Тип | Labels | Где |
| --- | --- | --- | --- | --- |
| `orders.created` | `orders_created_total` | Counter | `currency` | `OrderService.createOrder` |
| `orders.creation.duration` | `orders_creation_duration_seconds` | Timer | `currency` | вокруг `createOrder` |
| `orders.inventory.release_failures` | `orders_inventory_release_failures_total` | Counter | — | best-effort release после ошибки заказа |
| `orders.payment.results` | `orders_payment_results_total` | Counter | `status`, `outcome` | `PaymentResultHandler.handle` |
| `orders.payment.result.duration` | `orders_payment_result_duration_seconds` | Timer | `outcome` | вокруг `handle` |
| `orders.outbox.pending` | `orders_outbox_pending` | Gauge | — | `OutboxMetrics` |
| `orders.outbox.published` | `orders_outbox_published_total` | Counter | `event_type` | `OutboxPublisher` |
| `orders.outbox.publish.failures` | `orders_outbox_publish_failures_total` | Counter | `event_type`, `error_type` | `OutboxPublisher.recordFailure` |
| `orders.outbox.publish.duration` | `orders_outbox_publish_duration_seconds` | Timer | `event_type` | вокруг Kafka send |
| `orders.idempotency.replayed` | `orders_idempotency_replayed_total` | Counter | — | replay с совпавшим request hash |
| `orders.idempotency.conflicts` | `orders_idempotency_conflicts_total` | Counter | — | тот же ключ с другим payload |
| `orders.idempotency.race_recovered` | `orders_idempotency_race_recovered_total` | Counter | — | восстановление после unique violation |
| `orders.payment.conflicts` | `orders_payment_conflicts_total` | Counter | `reason`, `current_status`, `incoming_status` | terminal `PaymentResult` conflict |
| `orders.payment.conflicts.open` | `orders_payment_conflicts_open` | Gauge | — | неразрешённые конфликты |
| `orders.payment.dlt` | `orders_payment_dlt_total` | Counter | `error_type` | `PaymentResult` отправлен в DLT |
| `orders.payment.dlt.failures` | `orders_payment_dlt_failures_total` | Counter | `error_type` | не удалось опубликовать `PaymentResult` в DLT |
| `orders.outbox.dead.letter` | `orders_outbox_dead_letter` | Gauge | — | события в `outbox_dead_letter` |
| `orders.outbox.oldest.pending.age.seconds` | `orders_outbox_oldest_pending_age_seconds` | Gauge | — | возраст старейшего pending outbox-события |
| `orders.outbox.dead_lettered` | `orders_outbox_dead_lettered_total` | Counter | `event_type` | события, перемещённые в dead letter |
| `orders.outbox.retries` | `orders_outbox_retries_total` | Counter | — | повторные попытки outbox |
| `orders.outbox.skipped_not_pending` | `orders_outbox_skipped_not_pending_total` | Counter | — | `OrderCreated` для не-`PENDING` заказа |
| `orders.pending.stale` | `orders_pending_stale` | Gauge | — | старые `PENDING` заказы; только alert, статус не меняется |
| `orders.pending.stale.detected` | `orders_pending_stale_detected_total` | Counter | — | обнаружения stale-заказа |

`outcome` для `orders.payment.results`:

- `confirmed` — заказ подтверждён;
- `cancelled` — заказ отменён;
- `timed_out` — заказ отменён по `PAYMENT_TIMEOUT`;
- `duplicate` — событие уже обработано;
- `already_terminal` — тот же терминальный статус уже установлен;
- `conflict` — конфликт с терминальным статусом записан в `payment_conflicts`;
- `invalid` — невалидный envelope/payload или неизвестный статус;
- `unknown_order` — заказ не найден;
- `mismatch` — не совпали amount/currency.

`status` ограничен значениями `SUCCEEDED`, `DECLINED`, `FAILED`, `TIMED_OUT`; любое другое значение
из невалидного события превращается в `UNKNOWN`, чтобы не было cardinality-взрыва.

`error_type` для `orders.payment.dlt` и `orders.payment.dlt.failures`: `permanent`,
`deserialization`, `data_access`, `other`.

Gauge `orders.outbox.pending` читает БД при scrape (`countPending` по partial index
`published_at IS NULL`), а не на каждом HTTP-запросе.

## `payment-service`: кастомные метрики

| Micrometer | Prometheus | Тип | Labels | Где |
| --- | --- | --- | --- | --- |
| `payments.created` | `payments_created_total` | Counter | `currency` | `OrderCreatedHandler.handle` |
| `payments.created_without_payment_method` | `payments_created_without_payment_method_total` | Counter | — | `OrderCreatedHandler.handle`: платёж создан без пригодного способа оплаты |
| `payments.creation.duration` | `payments_creation_duration_seconds` | Timer | — | вокруг `handle` |
| `payments.payment_methods.bound` | `payments_payment_methods_bound_total` | Counter | `status` | `PaymentMethodService.bind` / `confirm`; `ACTIVE`, `PENDING_3DS` |
| `payments.inbox.duplicates` | `payments_inbox_duplicates_total` | Counter | — | duplicate-ветка inbox |
| `payments.order_events.dlt` | `payments_order_events_dlt_total` | Counter | `error_type` | `OrderCreated` отправлен в DLT |
| `payments.processing.claimed` | `payments_processing_claimed_total` | Counter | — | `claimDuePayments` |
| `payments.processing.completed` | `payments_processing_completed_total` | Counter | `status` | терминальные исходы (`SUCCEEDED`, `DECLINED`, `FAILED`) |
| `payments.processing.failed` | `payments_processing_failed_total` | Counter | `reason` | только `FAILED` |
| `payments.processing.reconciliation_required` | `payments_processing_reconciliation_required_total` | Counter | `reason` | списание вышло за бюджет/исход неоднозначен |
| `payments.retry.scheduled` | `payments_retry_scheduled_total` | Counter | — | retry не исчерпан |
| `payments.mit.unusable_payment_method` | `payments_mit_unusable_payment_method_total` | Counter | — | `PaymentRetryWorker`: способ оплаты отсутствует, неактивен или не прошёл проверку |
| `payments.reconciliation.pending` | `payments_reconciliation_pending` | Gauge | — | платежи без подтверждённого исхода PSP |
| `payments.manual.reconciliation.pending` | `payments_manual_reconciliation_pending` | Gauge | — | платежи, ожидающие ручной сверки |
| `payments.manual.reconciliation.oldest.age.seconds` | `payments_manual_reconciliation_oldest_age_seconds` | Gauge | — | возраст самого старого платежа в ручной очереди |
| `payments.reconciling.stuck` | `payments_reconciling_stuck` | Gauge | — | платежи в `RECONCILING` дольше processing lease |
| `payments.manual.reconciliation.required` | `payments_manual_reconciliation_required_total` | Counter | `reason` | переход в ручную очередь |
| `payments.manual.reconciliation.attempts` | `payments_manual_reconciliation_attempts_total` | Counter | — | запуски ручной попытки |
| `payments.manual.reconciliation.resolved` | `payments_manual_reconciliation_resolved_total` | Counter | `result` | исход ручной попытки |
| `payments.manual.reconciliation.duration` | `payments_manual_reconciliation_duration_seconds` | Timer | `result` | длительность ручной попытки |
| `payments.auto.reconciliation.exhausted` | `payments_auto_reconciliation_exhausted_total` | Counter | — | auto reconciliation исчерпала попытки |
| `payments.gateway.lookup` | `payments_gateway_lookup_total` | Counter | `source`, `result` | lookup в PSP |
| `payments.gateway.lookup.duration` | `payments_gateway_lookup_duration_seconds` | Timer | `source`, `result` | длительность lookup |
| `payments.reconciliation.retry_scheduled` | `payments_reconciliation_retry_scheduled_total` | Counter | — | read-only сверку нужно повторить |
| `payments.reconciliation.resolved` | `payments_reconciliation_resolved_total` | Counter | `status` | сверка подтвердила исход (`APPROVED`, `DECLINED`, `NOT_FOUND`) |
| `payments.reconciliation.deferred` | `payments_reconciliation_deferred_total` | Counter | — | auto reconciliation отложила неопределённый исход |
| `payments.gateway.requests` | `payments_gateway_requests_total` | Counter | `result` | `PaymentRetryWorker` |
| `payments.gateway.request.duration` | `payments_gateway_request_duration_seconds` | Timer | `result` | вокруг `PaymentGateway.charge` |
| `payments.processing.attempt.duration` | `payments_processing_attempt_duration_seconds` | Timer | `outcome` | полная обработка одного claim |
| `payments.outbox.pending` | `payments_outbox_pending` | Gauge | — | `PaymentResultOutboxMetrics` |
| `payments.outbox.published` | `payments_outbox_published_total` | Counter | `event_type` | publisher success |
| `payments.outbox.publish.failures` | `payments_outbox_publish_failures_total` | Counter | `event_type`, `error_type` | publisher failure |
| `payments.outbox.publish.duration` | `payments_outbox_publish_duration_seconds` | Timer | `event_type` | вокруг Kafka send |

`result` для `payments.gateway.requests` и `payments.gateway.request.duration`:
`approved`, `declined`, `transient_error`, `permanent_error`, `unknown_outcome`.

`reason` для `payments.processing.failed`: `permanent_error`,
`reconciliation_confirmed_no_charge`; для
`payments.processing.reconciliation_required`: `deadline_or_attempt_limit`,
`reconciliation_required`; для `payments.manual.reconciliation.required`:
`reconciliation_attempts_exhausted`, `manual_retry`.

`outcome` для `payments.processing.attempt.duration`: `succeeded`, `declined`,
`retried`, `failed`, `reconciliation_required`.

`source` для `payments.gateway.lookup`: `auto_retry`, `auto_reconciliation`, `manual`.  
`result` для lookup: `found`, `not_found`, `unknown`, `transient`, `permanent`.  
`status` для `payments.reconciliation.resolved`: `APPROVED`, `DECLINED`, `NOT_FOUND`.

`result` для `payments.manual.reconciliation.resolved` и
`payments.manual.reconciliation.duration`: `still_manual`, `completed_approved`,
`completed_declined`, `completed_failed`, `charge_approved`, `charge_declined`.
Режим `LOOKUP_ONLY` не увеличивает `payments.manual.reconciliation.resolved`; его lookup
учитывается в `payments.gateway.lookup{source="manual"}`.

`DECLINED` учитывается только в `completed{status="DECLINED"}` и не попадает в
`failed{reason=...}`.

## `notification-service`: кастомные метрики

| Micrometer | Prometheus | Тип | Labels | Где |
| --- | --- | --- | --- | --- |
| `notifications.created` | `notifications_created_total` | Counter | `type` | `OrderCreatedHandler` / `PaymentResultHandler` |
| `notifications.creation.duration` | `notifications_creation_duration_seconds` | Timer | `type` | вокруг обработки входящего события |
| `notifications.inbox.duplicates` | `notifications_inbox_duplicates_total` | Counter | — | duplicate-ветка inbox |
| `notifications.inbound.dlt` | `notifications_inbound_dlt_total` | Counter | `topic` | входящее событие отправлено в DLT (`order-events`, `payment-results`) |
| `notifications.processing.claimed` | `notifications_processing_claimed_total` | Counter | — | `claimDueNotifications` |
| `notifications.processing.completed` | `notifications_processing_completed_total` | Counter | `status` | `ACCEPTED`, `SENT`, `FAILED` |
| `notifications.processing.failed` | `notifications_processing_failed_total` | Counter | `reason` | `permanent_error`, `retries_exhausted`, `lease_expired` |
| `notifications.processing.lease_expired` | `notifications_processing_lease_expired_total` | Counter | — | `failExpiredProcessing` вернул записи |
| `notifications.processing.lease_lost` | `notifications_processing_lease_lost_total` | Counter | — | проверка/продление lease перед отправкой не нашла claim |
| `notifications.retry.scheduled` | `notifications_retry_scheduled_total` | Counter | — | retry не исчерпан |
| `notifications.gateway.requests` | `notifications_gateway_requests_total` | Counter | `result` | `accepted`, `delivered`, transient/permanent error |
| `notifications.gateway.request.duration` | `notifications_gateway_request_duration_seconds` | Timer | `result` | вокруг `NotificationGateway.send` |
| `notifications.processing.attempt.duration` | `notifications_processing_attempt_duration_seconds` | Timer | `outcome` | полная обработка одного claim |
| `notifications.outbox.pending` | `notifications_outbox_pending` | Gauge | — | `NotificationOutboxMetrics` |
| `notifications.outbox.published` | `notifications_outbox_published_total` | Counter | `event_type` | publisher success |
| `notifications.outbox.publish.failures` | `notifications_outbox_publish_failures_total` | Counter | `event_type`, `error_type` | publisher failure |
| `notifications.outbox.publish.duration` | `notifications_outbox_publish_duration_seconds` | Timer | `event_type` | вокруг Kafka send |

`type`: `ORDER_CREATED`, `PAYMENT_SUCCEEDED`, `PAYMENT_FAILED`, `PAYMENT_TIMED_OUT` (для
`notifications.creation.duration` также `UNKNOWN`).

`topic` для `notifications.inbound.dlt`: `order-events`, `payment-results`.

`result`: `accepted`, `delivered`, `transient_error`, `permanent_error`.

`outcome` для `notifications.processing.attempt.duration`: `accepted`, `delivered`,
`retried`, `failed`, `lease_lost`.

## `product-service`: метрики

| Micrometer | Prometheus | Тип | Labels | Где |
| --- | --- | --- | --- | --- |
| `products.stock.reservations` | `products_stock_reservations_total` | Counter | `result` | `InventoryReservationService.reserve` |
| `products.stock.confirmations` | `products_stock_confirmations_total` | Counter | `result` | подтверждение по `payment-results` |
| `products.stock.releases` | `products_stock_releases_total` | Counter | `result` | освобождение/истечение |
| `products.stock.expired` | `products_stock_expired_total` | Counter | — | `StockExpiryScheduler` |
| `products.stock.reservations.active` | `products_stock_reservations_active` | Gauge | — | количество `ACTIVE`-резервов |
| `products.inventory.payment.results` | `products_inventory_payment_results_total` | Counter | `status`, `outcome` | `PaymentResultInventoryHandler` |
| `products.inventory.payment.duration` | `products_inventory_payment_duration_seconds` | Timer | `outcome` | вокруг обработки события |
| `products.inventory.conflicts` | `products_inventory_conflicts_total` | Counter | `reason` | бизнес-конфликты склада |
| `products.inventory.conflicts.open` | `products_inventory_conflicts_open` | Gauge | — | незакрытые `inventory_conflicts` |
| `products.inventory.dlt` | `products_inventory_dlt_total` | Counter | `error_type` | событие отправлено в DLT |
| `products.inventory.dlt.failures` | `products_inventory_dlt_failures_total` | Counter | `error_type` | не удалось отправить в DLT |

`result` для резервов: `reserved`, `insufficient`, `duplicate`, `conflict`.
`result` для подтверждений: `confirmed`, `late_confirmed`, `duplicate`, `conflict`.
`result` для освобождений: `released`, `expired`, `duplicate`, `conflict`.
`outcome` для событий: `confirmed`, `late_confirmed`, `released`, `duplicate`,
`missing`, `conflict`, `invalid`.
`reason` для конфликтов: `INSUFFICIENT_STOCK_AFTER_EXPIRY`, `SUCCEEDED_AFTER_RELEASE`,
`FAILED_AFTER_CONFIRMED`, `RESERVATION_NOT_FOUND`, `STOCK_INCONSISTENCY`, `OTHER`.
`error_type` для `products.inventory.dlt` и `products.inventory.dlt.failures`:
`permanent`, `deserialization`, `data_access`, `other`.

Метрики низкого остатка намеренно не добавлялись: `lowStock` отдаётся только в
API товара.

### Алерты

- `ProductInventoryConflict` — `increase(products_inventory_conflicts_total[5m]) > 0`,
  severity `critical`;
- `ProductInventoryConflictOpen` — `products_inventory_conflicts_open > 0` дольше
  15 минут, severity `critical`.

## `customer-service`: метрики

| Micrometer | Prometheus | Тип | Labels | Где |
| --- | --- | --- | --- | --- |
| `customers.created` | `customers_created_total` | Counter | — | `CustomerService.create` |
| `customers.updated` | `customers_updated_total` | Counter | — | `CustomerService.update` |
| `customers.lookup` | `customers_lookup_total` | Counter | `result` | `CustomerService.get` |

`result` для lookup: `found`, `not_found`.

### Алерты

- `CustomerServiceDown` — `up{job="customer-service"} == 0` дольше 2 минут,
  severity `critical`.

## `seller-service`: метрики

| Micrometer | Prometheus | Тип | Labels | Где |
| --- | --- | --- | --- | --- |
| `sellers.created` | `sellers_created_total` | Counter | — | `SellerService.create` |
| `sellers.updated` | `sellers_updated_total` | Counter | — | `SellerService.update` |
| `sellers.lookup` | `sellers_lookup_total` | Counter | `result` | `SellerService.get` |

`result` для lookup: `found`, `not_found`.

### Алерты

- `SellerServiceDown` — `up{job="seller-service"} == 0` дольше 2 минут,
  severity `critical`.

## `cart-service`: метрики

| Micrometer | Prometheus | Тип | Labels | Где |
| --- | --- | --- | --- | --- |
| `carts.items.changed` | `carts_items_changed_total` | Counter | `action` | `CartService` |
| `carts.expired` | `carts_expired_total` | Counter | — | `CartCleanupScheduler` / `CartService.cleanupExpired` |

`action`: `add`, `set`, `remove`, `clear`, `merge`; счётчик увеличивается только
при фактическом изменении корзины. `carts_expired_total` увеличивается на число
удалённых просроченных корзин (TTL по умолчанию `30d`, очистка раз в `1h`).

### Алерты

- `CartServiceDown` — `up{job="cart-service"} == 0` дольше 2 минут,
  severity `critical`.

## `media-service`: метрики

| Micrometer | Prometheus | Тип | Labels | Где |
| --- | --- | --- | --- | --- |
| `media.uploads` | `media_uploads_total` | Counter | `entity`, `result` | `MediaService.upload` |
| `media.variants.generated` | `media_variants_generated_total` | Counter | `variant` | `MediaService.upload` |
| `media.deletes` | `media_deletes_total` | Counter | `entity` | `MediaService.delete`/`deleteEntity` |
| `media.orphans.deleted` | `media_orphans_deleted_total` | Counter | — | `MediaOrphanReconciler` |
| `media.orphans.delete.failures` | `media_orphans_delete_failures_total` | Counter | — | `MediaOrphanReconciler` |

`entity`: `product`, `seller`, `customer`, `site_banner`. `variant`: `original`, `large`,
`medium`, `thumb`. `result`: `success`, `failure`. Файлы и метаданные принадлежат
`media-service` (PostgreSQL + MinIO).

### Алерты

- `MediaServiceDown` — `up{job="media-service"} == 0` дольше 2 минут, severity `critical`.

## `bff`: метрики

| Micrometer | Prometheus | Тип | Labels | Где |
| --- | --- | --- | --- | --- |
| `bff.upstream.requests` | `bff_upstream_requests_total` | Counter | `upstream`, `result` | `UpstreamHttpClient` / `MediaClient` |

`upstream`: `order-service`, `payment-service`, `product-service`,
`customer-service`, `seller-service`, `notification-service`, `cart-service`,
`media-service`.
`result`: `success`, `client_error`, `server_error`, `timeout`, `unavailable`.
Стандартные `http.server.requests` и JVM-метрики BFF отдаёт через Actuator;
своей БД и Kafka у BFF нет.

### Алерты

- `BffServiceDown` — `up{job="bff"} == 0` дольше 2 минут, severity `critical`.

## Labels и кардинальность

Разрешённые labels:

| Label | Значения |
| --- | --- |
| `application` | `order-service`, `payment-service`, `notification-service`, `product-service`, `seller-service`, `customer-service`, `cart-service`, `media-service`, `bff` |
| `currency` | ISO-код, например `USD` |
| `action` | `add`, `set`, `remove`, `clear`, `merge` |
| `entity` | `product`, `seller`, `customer`, `site_banner` |
| `variant` | `original`, `large`, `medium`, `thumb` |
| `event_type` | `OrderCreated`, `PaymentSucceeded`, `PaymentFailed`, `PaymentTimedOut`, `NotificationAccepted`, `NotificationSent`, `NotificationFailed` |
| `type` | `ORDER_CREATED`, `PAYMENT_SUCCEEDED`, `PAYMENT_FAILED`, `PAYMENT_TIMED_OUT`, `UNKNOWN` |
| `status` | `SUCCEEDED`, `DECLINED`, `FAILED`, `TIMED_OUT`, `ACCEPTED`, `SENT`, `APPROVED`, `NOT_FOUND`, `ACTIVE`, `PENDING_3DS` (и `UNKNOWN` для невалидных событий) |
| `outcome` | `confirmed`, `cancelled`, `timed_out`, `duplicate`, `already_terminal`, `conflict`, `invalid`, `unknown_order`, `mismatch`, `late_confirmed`, `released`, `missing`, `succeeded`, `retried`, `failed`, `reconciliation_required`, `accepted`, `delivered`, `lease_lost` |
| `result` | `approved`, `declined`, `accepted`, `delivered`, `transient_error`, `permanent_error`, `unknown_outcome`, `reserved`, `insufficient`, `confirmed`, `late_confirmed`, `released`, `expired`, `duplicate`, `conflict`, `found`, `not_found`, `unknown`, `transient`, `permanent`, `still_manual`, `completed_approved`, `completed_declined`, `completed_failed`, `charge_approved`, `charge_declined`, `success`, `failure`, `client_error`, `server_error`, `timeout`, `unavailable` |
| `current_status` | `CONFIRMED`, `CANCELLED` |
| `incoming_status` | `SUCCEEDED`, `DECLINED`, `FAILED` |
| `source` | `auto_retry`, `auto_reconciliation`, `manual` |
| `upstream` | `order-service`, `payment-service`, `product-service`, `customer-service`, `seller-service`, `notification-service`, `cart-service`, `media-service` |
| `topic` | `order-events`, `payment-results` |
| `reason` | `permanent_error`, `reconciliation_required`, `deadline_or_attempt_limit`, `reconciliation_confirmed_no_charge`, `reconciliation_attempts_exhausted`, `manual_retry`, `retries_exhausted`, `lease_expired`, `SUCCEEDED_AFTER_CANCELLED`, `FAILED_AFTER_CONFIRMED`, `OTHER_TERMINAL_CONFLICT`, `INSUFFICIENT_STOCK_AFTER_EXPIRY`, `SUCCEEDED_AFTER_RELEASE`, `RESERVATION_NOT_FOUND`, `STOCK_INCONSISTENCY`, `OTHER` |
| `error_type` | простой класс исключения, например `RuntimeException`; для `orders.payment.dlt` и `products.inventory.dlt`: `permanent`, `deserialization`, `data_access`, `other` |

Запрещено использовать в labels: `orderId`, `paymentId`, `eventId`, `customerId`,
`productId`, тексты исключений, произвольные URI и любые значения с неограниченным
множеством. Для идентификаторов есть логи и трейсы.

## PromQL примеры

```promql
# targets
up{job=~"order-service|payment-service|notification-service|product-service|seller-service|customer-service|cart-service|media-service|bff"}

# RPS и ошибки
sum by (job) (rate(http_server_requests_seconds_count[5m]))
sum(rate(http_server_requests_seconds_count{job="order-service",status=~"5.."}[5m])) > 0

# p95 latency
histogram_quantile(
  0.95,
  sum by (le, job) (rate(http_server_requests_seconds_bucket[5m]))
)

# застрявший outbox
orders_outbox_pending
payments_outbox_pending
notifications_outbox_pending

# ошибки публикации outbox
rate(orders_outbox_publish_failures_total[5m]) > 0
rate(payments_outbox_publish_failures_total[5m]) > 0
rate(notifications_outbox_publish_failures_total[5m]) > 0

# сверка неопределённых платежей и retry
payments_reconciliation_pending
increase(payments_processing_reconciliation_required_total[5m]) > 0
increase(notifications_processing_lease_expired_total[5m]) > 0
rate(notifications_processing_failed_total{reason="retries_exhausted"}[5m])

# шлюзы
rate(payments_gateway_requests_total{result="transient_error"}[5m]) > 0.1
rate(payments_gateway_requests_total{result="approved"}[5m])
rate(notifications_gateway_requests_total{result="transient_error"}[5m]) > 0.1
rate(notifications_gateway_requests_total{result="accepted"}[5m])
rate(notifications_gateway_requests_total{result="delivered"}[5m])

# бизнес-поток
rate(orders_created_total[5m])
sum by (status, outcome) (rate(orders_payment_results_total[5m]))
rate(payments_created_total[5m])
sum by (status) (rate(payments_processing_completed_total[5m]))
rate(notifications_created_total[5m])
sum by (status) (rate(notifications_processing_completed_total[5m]))
sum by (type) (rate(notifications_created_total[5m]))

# склад
sum by (result) (rate(products_stock_reservations_total[5m]))
sum by (result) (rate(products_stock_confirmations_total[5m]))
products_stock_reservations_active
products_inventory_conflicts_open
increase(products_inventory_conflicts_total[5m])

# пул соединений
hikaricp_connections_active
hikaricp_connections_pending > 0

# корзина
sum by (action) (rate(carts_items_changed_total[5m]))
increase(carts_expired_total[5m])

# медиа
sum by (entity, result) (rate(media_uploads_total[5m]))
sum by (variant) (rate(media_variants_generated_total[5m]))
increase(media_uploads_total{result="failure"}[5m])

# BFF → upstream
sum by (upstream, result) (rate(bff_upstream_requests_total[5m]))
rate(bff_upstream_requests_total{result="client_error"}[5m])
rate(bff_upstream_requests_total{result=~"timeout|unavailable|server_error"}[5m])
```

## Проверка

1. Actuator:

   ```powershell
   curl.exe http://localhost:8080/actuator/prometheus
   curl.exe http://localhost:8081/actuator/prometheus
   curl.exe http://localhost:8083/actuator/prometheus
   curl.exe http://localhost:8085/actuator/prometheus
   curl.exe http://localhost:8086/actuator/prometheus
   curl.exe http://localhost:8089/actuator/prometheus
   curl.exe http://localhost:8087/actuator/prometheus
   curl.exe http://localhost:8088/actuator/prometheus
   curl.exe http://localhost:8090/actuator/prometheus
   ```

2. Prometheus targets и конфиг:

   ```powershell
   curl.exe "http://localhost:9090/api/v1/targets"
   docker compose exec prometheus promtool check config /etc/prometheus/prometheus.yml
   docker compose exec prometheus promtool check rules /etc/prometheus/alerts.yml
   ```

   Все job (`order-service`, `payment-service`, `notification-service`,
   `product-service`, `seller-service`, `customer-service`, `cart-service`, `media-service`, `bff`) должны быть `UP`.

3. Запросы:

   ```powershell
   curl.exe "http://localhost:9090/api/v1/query?query=up"
   curl.exe "http://localhost:9090/api/v1/query?query=orders_created_total"
   curl.exe "http://localhost:9090/api/v1/query?query=payments_gateway_requests_total"
   curl.exe "http://localhost:9090/api/v1/query?query=notifications_created_total"
   ```

4. E2E: создать заказ через `POST /api/orders`; после `CONFIRMED`/`SUCCEEDED` проверить,
   что выросли `orders_created_total`, `orders_payment_results_total`,
   `payments_created_total`, `payments_gateway_requests_total`,
   `payments_processing_completed_total`, `notifications_created_total`,
   `notifications_gateway_requests_total`,
   `notifications_processing_completed_total`. Для BFF проверить
   `bff_upstream_requests_total` после запросов через `/api/**`.

5. Grafana: `http://localhost:3000` → Dashboards →
   `Order, Payment, Notification, Product, Seller, Customer, Cart, Media & BFF Services`.
   Datasource `Prometheus Services` указывает на отдельный Prometheus-сервис,
   LGTM остаётся для OTel traces/logs.

## Особенность тестов

Spring Boot test support по умолчанию выключает экспорт метрик
(`management.defaults.metrics.export.enabled=false`), поэтому тест
`ActuatorPrometheusIntegrationTest` в каждом Java-сервисе явно включает
`management.prometheus.metrics.export.enabled=true`. В runtime-конфигурации это не
требуется.

## Остаточные опциональные пункты

- `payments.outbox.oldest.pending.age` не реализован: для платежей достаточно gauge
  `payments_outbox_pending`, чтобы не добавлять лишний запрос на каждый scrape. У
  `order-service` gauge `orders.outbox.oldest.pending.age.seconds` уже есть и
  используется в алерте `OrderOutboxOldestPending`.
- Пороговые значения алертов стартовые; их нужно уточнить после наблюдения за реальной
  нагрузкой.
