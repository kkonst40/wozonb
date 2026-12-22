# WozonB — Frontend

Каркас клиентского приложения на **Angular 22 + Vite (Angular CLI application builder)**.
Приложение работает через `bff` по HTTP; данные карты вводятся только на hosted-странице
внешнего mock PSP (`payment-gateway`).

## Требования

- Node.js `^24.15.0` (или `^22.22.3 || >=26`, см. `engines` Angular CLI 22);
- npm;
- запущенный backend: `make up` (или `docker compose up -d --build`).

## Запуск в Docker / Compose

`make up` (или `docker compose up -d --build`) поднимает `frontend` вместе со всем
стеком: multi-stage Dockerfile собирает Angular production-сборку через
`node:24-alpine` и раздаёт её через `nginx:1.27-alpine`.

- приложение: `http://localhost:5173`;
- nginx проксирует `/api` на `http://bff:8080` (same-origin, cookie работают без
  CORS);
- `/healthz` отдаёт `{"status":"ok"}` для healthcheck;
- runtime-конфиг `config.js` генерируется при старте контейнера из env:
  - `API_BASE_URL` (по умолчанию `/api`);
  - `PAYMENT_GATEWAY_HOSTED_URL` (по умолчанию `http://localhost:8082/hosted`).

Отдельно:

```bash
docker compose up -d --build frontend
```

## Локальный запуск (Vite)

```bash
cd frontend
npm install
npm start
```

Dev-сервер поднимется на `http://localhost:5173`. Vite-прокси из `proxy.conf.json`
перенаправляет `/api` на BFF `http://localhost:8087`; cookie работают как same-origin.

Если BFF запущен на другом порту, поправьте `proxy.conf.json` или передайте свой
proxy-config:

```bash
npm start -- --proxy-config proxy.custom.json
```

PSP hosted page по умолчанию открывается на `http://localhost:8082/hosted`
(`public/config.js` / `src/app/core/config.ts`). В контейнере адрес можно изменить
env `PAYMENT_GATEWAY_HOSTED_URL`; при локальном запуске — поменять `public/config.js`
или задать `window.__APP_CONFIG__` до загрузки приложения:

```html
<script>
  window.__APP_CONFIG__ = {
    apiBaseUrl: '/api',
    paymentGatewayHostedUrl: 'http://localhost:8082/hosted'
  };
</script>
```

### Сборка и тесты

```bash
npm run build                 # production-сборка в dist/frontend
npm test -- --watch=false     # Vitest
```

Без установленного Node в этом окружении команды можно запускать в контейнере:

```powershell
docker run --rm -v "${PWD}:/work" -w /work node:24-alpine npm run build
docker run --rm -v "${PWD}:/work" -w /work node:24-alpine npm test -- --watch=false
```

## Что уже реализовано

- Оболочка приложения: шапка, навигация, счётчик корзины, вход/выход, ссылка на админку.
- Сессия покупателя: регистрация, вход по email, `GET /api/me`, выход; HttpOnly-cookie
  через `credentialsInterceptor` (`withCredentials: true`).
- Каталог: поиск, сортировка, пагинация, карточка товара, добавление в корзину.
- Корзина: у гостей в `localStorage` хранятся только `productId` и `quantity`, а
  актуальные цены, названия и доступность подтягиваются через публичный
  `POST /api/products/lookup`. После входа/регистрации локальные позиции
  идемпотентно объединяются с серверной (`POST /api/cart/merge`), дальше корзина
  живёт в `cart-service` через `/api/cart/**` с живыми ценами из каталога.
  Недоступные позиции не входят в сумму и блокируют оформление.
  Оформление заказа использует `Idempotency-Key` и выбранную карту; после нового
  заказа (`201`) состояние сбрасывается (серверную корзину очищает BFF), а при
  идемпотентном повторе (`200`) корзина сохраняется и перезагружается.
- Кошелёк: список карт (отозванные скрываются), привязка через popup hosted-страницы PSP
  (`postMessage`), выбор основной карты, отзыв.
- Заказы: список, детали, безопасный платёж и уведомления; поллинг, пока заказ `PENDING`.
- Уведомления: фильтр непрочитанных, отметка одного/всех, счётчик непрочитанных.
- Админка: вход по токену, layout и защищённые маршруты; разделы `products`, `orders`,
  `payments`, `notifications`, `customers` пока представлены каркасными страницами.
  Слой API (`AdminService`) и guard уже готовы — следующий шаг наполнение экранов.

## Структура

```text
src/app/
  core/
    config.ts                 # URL BFF API и hosted PSP
    models/api.models.ts      # типы контрактов BFF (клиентские и админские)
    api.utils.ts              # Idempotency-Key, ошибки, форматирование
    credentials.interceptor.ts
    session.service.ts        # signals + /api/auth, /api/me, admin session
    guards.ts                 # customerGuard, adminGuard
    catalog.service.ts
    wallet.service.ts
    orders.service.ts
    notifications.service.ts
    admin.service.ts
    cart.service.ts           # корзина: localStorage у гостей, /api/cart у вошедших
    psp-hosted.service.ts     # popup + postMessage обмен токеном с PSP
    status.utils.ts
  pages/
    catalog/, product/, auth/, account/, wallet/, cart/, orders/, notifications/, admin/
  app.ts / app.html / app.config.ts / app.routes.ts
```

## Интеграционные правила

- Контракт API — `docs/contracts/bff.md`; клиентские ответы BFF уже очищены от
  операционных полей, админские — содержат полные данные.
- PAN/CVV никогда не отправляются в Java BFF: форма карты открывается на
  `payment-gateway/hosted`, приложение получает `providerPaymentMethodId` через
  `postMessage` и отправляет его в `POST /api/payment-methods`.
- Для `POST /api/orders`, `POST /api/payment-methods` и складских корректировок
  используется `Idempotency-Key`; ключ хранится на попытку и переиспользуется при retry.
- Пока заказ `PENDING`, страница заказа опрашивает `GET /api/orders/{id}` раз в 1.5 с.
- Корзина гостя хранится в `localStorage` как `{productId, quantity}` (старый формат
  со снимками цены читается и мигрирует); при открытии корзины `CartService` вызывает
  публичный `POST /api/products/lookup` и показывает актуальные цены/доступность. После
  входа/регистрации вызывается `POST /api/cart/merge` (идемпотентно по максимуму
  количеств), локальное хранилище очищается только при успехе, дальше используется
  `/api/cart/**`. После нового заказа (`201`) состояние сбрасывается, т.к. BFF
  best-effort очищает серверную корзину; при идемпотентном повторе (`200`) корзина
  перезагружается и остаётся доступной.
