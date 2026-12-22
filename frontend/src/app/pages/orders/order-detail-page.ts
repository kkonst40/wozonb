import { ChangeDetectionStrategy, Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';

import {
  errorMessage,
  formatCardBrand,
  formatDateTime,
  formatMoney,
  toApiErrorInfo,
} from '../../core/api.utils';
import { OrderDetail } from '../../core/models/api.models';
import { OrdersService } from '../../core/orders.service';
import {
  notificationStatusClass,
  notificationStatusLabel,
  notificationTypeLabel,
  orderStatusClass,
  orderStatusLabel,
  paymentStatusClass,
  paymentStatusLabel,
} from '../../core/status.utils';

@Component({
  selector: 'app-order-detail-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="row" style="margin-bottom: 14px">
      <a class="btn btn-ghost btn-sm" routerLink="/account/orders">← К заказам</a>
    </div>

    @if (loading() && !detail()) {
      <div class="skeleton">Загрузка заказа…</div>
    } @else if (error() && !detail()) {
      <div class="alert alert-error">{{ error() }}</div>
    } @else if (detail(); as data) {
      <div class="page-header">
        <div>
          <h1>Заказ {{ data.order.id.slice(0, 8) }}</h1>
        </div>
        <div class="row">
          <span [class]="orderStatusClass(data.order.status)">{{ orderStatusLabel(data.order.status) }}</span>
          @if (data.order.status === 'PENDING') {
            <span class="muted small">Статус обновится автоматически.</span>
          }
        </div>
      </div>

      @if (error()) {
        <div class="alert alert-error" style="margin-bottom: 14px">{{ error() }}</div>
      }

      @if (data.order.cancellationReason === 'PAYMENT_TIMEOUT') {
        <div class="alert alert-error" style="margin-bottom: 14px">
          Заказ отменён: истекло время ожидания оплаты.
        </div>
      }

      <div class="cart-layout">
        <section class="card">
          <div class="card-title-row">
            <h2>Состав заказа</h2>
            <span class="muted small">{{ date(data.order.createdAt) }}</span>
          </div>

          @for (item of data.order.items; track item.lineNumber) {
            <div class="cart-line">
              <div>
                <strong>{{ item.productName }}</strong>
              </div>
              <div class="row">
                <span>{{ item.quantity }} × {{ money(item.unitPrice, data.order.currency) }}</span>
                <strong>{{ money(item.unitPrice * item.quantity, data.order.currency) }}</strong>
              </div>
            </div>
          }

          <div class="summary-row summary-total" style="margin-top: 14px">
            <span>Итого</span>
            <span>{{ money(data.order.totalAmount, data.order.currency) }}</span>
          </div>
        </section>

        <aside class="stack">
          <section class="card stack">
            <h2>Оплата</h2>
            @if (data.payment; as payment) {
              <div class="row">
                <span [class]="paymentStatusClass(payment.status)">{{ paymentStatusLabel(payment.status) }}</span>
                @if (payment.status === 'PENDING') {
                  <span class="muted small">Платёж обрабатывается…</span>
                }
              </div>
              <dl class="kv">
                <dt>Сумма</dt>
                <dd>{{ money(payment.amount, payment.currency) }}</dd>
                <dt>Карта</dt>
                <dd>
                  @if (payment.cardBrand || payment.cardLast4) {
                    {{ brand(payment.cardBrand) }} •••• {{ payment.cardLast4 || '****' }}
                  } @else {
                    —
                  }
                </dd>
                <dt>Создан</dt>
                <dd>{{ date(payment.createdAt) }}</dd>
                @if (payment.completedAt) {
                  <dt>Завершён</dt>
                  <dd>{{ date(payment.completedAt) }}</dd>
                }
              </dl>
              @if (payment.failureReason) {
                <div class="alert alert-error">{{ payment.failureReason }}</div>
              }
            } @else {
              <div class="alert alert-info">Платёж ещё не создан — ожидаем подтверждения оплаты.</div>
            }
          </section>

          <section class="card stack">
            <div class="card-title-row">
              <h2>Уведомления по заказу</h2>
              <a class="small" routerLink="/account/notifications">Все уведомления</a>
            </div>
            @if (data.notifications.length === 0) {
              <p class="muted small">Уведомлений пока нет.</p>
            } @else {
              @for (notification of data.notifications; track notification.id) {
                <article class="notification-item">
                  <div class="row">
                    <span class="badge badge-accent">{{ typeLabel(notification.type) }}</span>
                    <span [class]="notificationClass(notification.status)">
                      {{ notificationLabel(notification.status) }}
                    </span>
                  </div>
                  <div style="margin-top: 8px"><strong>{{ notification.subject }}</strong></div>
                  <p class="notification-body">{{ notification.body }}</p>
                  <div class="muted small" style="margin-top: 8px">{{ date(notification.createdAt) }}</div>
                </article>
              }
            }
          </section>
        </aside>
      </div>
    }
  `,
})
export class OrderDetailPage implements OnInit, OnDestroy {
  private readonly route = inject(ActivatedRoute);
  private readonly ordersService = inject(OrdersService);

  protected readonly detail = signal<OrderDetail | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);

  private pollTimer: number | undefined;
  private refreshing = false;

  ngOnInit(): void {
    const orderId = this.route.snapshot.paramMap.get('orderId');
    if (!orderId) {
      this.error.set('Заказ не указан');
      this.loading.set(false);
      return;
    }
    this.load(orderId, false);
  }

  ngOnDestroy(): void {
    this.stopPolling();
  }

  private load(orderId: string, silent: boolean): void {
    if (!silent) {
      this.loading.set(true);
    }
    this.refreshing = true;
    this.ordersService.get(orderId).subscribe({
      next: (detail) => {
        this.detail.set(detail);
        this.loading.set(false);
        this.refreshing = false;
        if (detail.order.status === 'PENDING') {
          this.startPolling(orderId);
        } else {
          this.stopPolling();
        }
        if (silent) {
          this.error.set(null);
        }
      },
      error: (exception: unknown) => {
        this.refreshing = false;
        this.loading.set(false);
        if (!silent) {
          this.error.set(errorMessage(exception));
          return;
        }
        const info = toApiErrorInfo(exception);
        if (info.status === 401 || info.status === 403 || info.status === 404) {
          this.stopPolling();
          this.error.set(info.message);
        }
      },
    });
  }

  private startPolling(orderId: string): void {
    if (this.pollTimer !== undefined) {
      return;
    }
    this.pollTimer = window.setInterval(() => {
      if (!this.refreshing) {
        this.load(orderId, true);
      }
    }, 1500);
  }

  private stopPolling(): void {
    if (this.pollTimer !== undefined) {
      window.clearInterval(this.pollTimer);
      this.pollTimer = undefined;
    }
  }

  protected orderStatusLabel(status: string): string {
    return orderStatusLabel(status);
  }

  protected orderStatusClass(status: string): string {
    return orderStatusClass(status);
  }

  protected paymentStatusLabel(status: string): string {
    return paymentStatusLabel(status);
  }

  protected paymentStatusClass(status: string): string {
    return paymentStatusClass(status);
  }

  protected notificationLabel(status: string): string {
    return notificationStatusLabel(status);
  }

  protected notificationClass(status: string): string {
    return notificationStatusClass(status);
  }

  protected typeLabel(type: string): string {
    return notificationTypeLabel(type);
  }

  protected brand(value: string | null): string {
    return formatCardBrand(value);
  }

  protected money(amount: number, currency: string): string {
    return formatMoney(amount, currency);
  }

  protected date(value: string): string {
    return formatDateTime(value);
  }
}

