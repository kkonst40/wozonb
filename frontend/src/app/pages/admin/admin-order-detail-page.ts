import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { catchError, of } from 'rxjs';

import { errorMessage, formatCardBrand, formatDateTime, formatMoney } from '../../core/api.utils';
import { AdminService } from '../../core/admin.service';
import { AdminNotification, AdminOrderDetail, Customer } from '../../core/models/api.models';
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
  selector: 'app-admin-order-detail-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="row" style="margin-bottom: 14px">
      <a class="btn btn-ghost btn-sm" routerLink="/admin/orders">← К заказам</a>
      <span class="spacer"></span>
      <button class="btn btn-secondary btn-sm" type="button" [disabled]="loading()" (click)="load()">
        Обновить
      </button>
    </div>

    @if (loading() && !detail()) {
      <div class="skeleton">Загружаем заказ…</div>
    } @else if (error() && !detail()) {
      <div class="alert alert-error">{{ error() }}</div>
    } @else if (detail(); as data) {
      <div class="page-header">
        <div>
          <h1>Заказ {{ data.order.id.slice(0, 8) }}</h1>
          <p>Детали заказа, платёж и уведомления.</p>
        </div>
        <div class="row">
          <span [class]="statusClass(data.order.status)">{{ statusLabel(data.order.status) }}</span>
          <span class="muted small">{{ date(data.order.createdAt) }}</span>
        </div>
      </div>

      @if (error()) {
        <div class="alert alert-error" style="margin-bottom: 14px">{{ error() }}</div>
      }
      @if (data.order.status === 'CANCELLED') {
        <div class="alert alert-error" style="margin-bottom: 14px">
          Заказ отменён: {{ cancellationLabel(data.order.cancellationReason) }}
        </div>
      }

      <div class="stack">
        <div class="cart-layout">
          <div class="stack">
            <section class="card">
              <div class="card-title-row">
                <h2>Позиции заказа</h2>
                <span class="muted small">Позиций: {{ data.order.items.length }}</span>
              </div>
              @if (data.order.items.length === 0) {
                <p class="muted small" style="margin: 0">В заказе нет позиций.</p>
              }
              @for (item of data.order.items; track item.lineNumber) {
                <div class="cart-line">
                  <div>
                    <strong>{{ item.productName }}</strong>
                    <div class="muted small">Позиция {{ item.lineNumber }}</div>
                  </div>
                  <div class="row">
                    <span>{{ item.quantity }} × {{ money(item.unitPrice, data.order.currency) }}</span>
                    <strong>{{ money(item.quantity * item.unitPrice, data.order.currency) }}</strong>
                  </div>
                </div>
              }
              <div class="summary-row summary-total" style="margin-top: 14px">
                <span>Итого</span>
                <span>{{ money(data.order.totalAmount, data.order.currency) }}</span>
              </div>
            </section>

            <section class="card stack" id="payment">
              <div class="card-title-row">
                <h2>Платёж</h2>
                @if (data.payment; as payment) {
                  <span [class]="paymentStatusClass(payment.status)">{{ paymentStatusLabel(payment.status) }}</span>
                }
              </div>
              @if (data.payment; as payment) {
                <dl class="kv">
                  <dt>Сумма</dt>
                  <dd>{{ money(payment.amount, payment.currency) }}</dd>
                  <dt>Карта</dt>
                  <dd>{{ cardLabel(payment.cardBrand, payment.cardLast4) }}</dd>
                  <dt>Статус</dt>
                  <dd>{{ paymentStatusLabel(payment.status) }}</dd>
                  <dt>Попыток списания</dt>
                  <dd>{{ payment.attemptCount }}</dd>
                  <dt>Попыток сверки</dt>
                  <dd>{{ payment.reconciliationAttemptCount }}</dd>
                  <dt>Ручных повторов</dt>
                  <dd>{{ payment.manualRetryCount }}</dd>
                  <dt>Код отказа</dt>
                  <dd>{{ payment.declineCode || '—' }}</dd>
                  <dt>Последняя ошибка</dt>
                  <dd>{{ payment.lastError || '—' }}</dd>
                  <dt>Ссылка в платёжной системе</dt>
                  <dd class="mono">{{ payment.gatewayReference || '—' }}</dd>
                  <dt>Создан</dt>
                  <dd>{{ date(payment.createdAt) }}</dd>
                  <dt>Завершён</dt>
                  <dd>{{ date(payment.completedAt) }}</dd>
                  <dt>Ожидает ручной сверки с</dt>
                  <dd>{{ date(payment.manualReconciliationSince) }}</dd>
                </dl>
                @if (payment.status === 'MANUAL_RECONCILIATION_REQUIRED') {
                  <a class="btn btn-secondary btn-sm" routerLink="/admin/payments">Перейти к ручной сверке</a>
                }
              } @else {
                <div class="alert alert-info">Платёж ещё не создан.</div>
              }
            </section>
          </div>

          <aside class="stack">
            <section class="card">
              <h2>Сводка</h2>
              <dl class="kv">
                <dt>Покупатель</dt>
                <dd>{{ customerLabel(data.order.customerId) }}</dd>
                <dt>Статус</dt>
                <dd>{{ statusLabel(data.order.status) }}</dd>
                <dt>Валюта</dt>
                <dd>{{ data.order.currency }}</dd>
                <dt>Сумма</dt>
                <dd>{{ money(data.order.totalAmount, data.order.currency) }}</dd>
                <dt>Создан</dt>
                <dd>{{ date(data.order.createdAt) }}</dd>
                @if (data.order.status === 'CANCELLED') {
                  <dt>Причина отмены</dt>
                  <dd>{{ cancellationLabel(data.order.cancellationReason) }}</dd>
                }
              </dl>
            </section>

            <section class="card stack">
              <div class="card-title-row">
                <h2>Уведомления</h2>
                <span class="muted small">Всего: {{ data.notifications.length }}</span>
              </div>
              @if (data.notifications.length === 0) {
                <p class="muted small" style="margin: 0">Уведомлений по заказу нет.</p>
              }
              @for (item of data.notifications; track item.id) {
                <article class="notification-item">
                  <div class="row" style="justify-content: space-between">
                    <strong>{{ item.subject }}</strong>
                    <span class="muted small">{{ date(item.createdAt) }}</span>
                  </div>
                  <div class="row" style="margin-top: 6px">
                    <span class="badge badge-accent">{{ typeLabel(item.type) }}</span>
                    <span [class]="notificationStatusClass(item.status)">{{ notificationStatusLabel(item.status) }}</span>
                  </div>
                  <div class="muted small" style="margin-top: 6px">Получатель: {{ item.recipient }}</div>
                  @if (item.body) {
                    <p class="notification-body">{{ item.body }}</p>
                  }
                  @if (item.lastError) {
                    <div class="alert alert-error" style="margin-top: 8px">Ошибка: {{ item.lastError }}</div>
                  }
                  <dl class="kv" style="margin-top: 8px">
                    <dt>Попыток доставки</dt>
                    <dd>{{ item.attemptCount }}</dd>
                    <dt>Принято</dt>
                    <dd>{{ date(item.acceptedAt) }}</dd>
                    <dt>Отправлено</dt>
                    <dd>{{ date(item.sentAt) }}</dd>
                    <dt>Прочитано</dt>
                    <dd>{{ item.readAt ? date(item.readAt) : 'Не прочитано' }}</dd>
                  </dl>
                </article>
              }
            </section>
          </aside>
        </div>
      </div>
    }
  `,
})
export class AdminOrderDetailPage implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly admin = inject(AdminService);

  protected readonly detail = signal<AdminOrderDetail | null>(null);
  protected readonly customers = signal<Customer[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  private orderId: string | null = null;

  ngOnInit(): void {
    this.orderId = this.route.snapshot.paramMap.get('orderId');
    this.admin
      .listAllCustomers()
      .pipe(catchError(() => of([])))
      .subscribe((customers) => this.customers.set(customers));
    this.load();
  }

  protected load(): void {
    if (!this.orderId) {
      this.error.set('Заказ не указан.');
      this.loading.set(false);
      return;
    }
    this.loading.set(true);
    this.error.set(null);
    this.admin.getOrder(this.orderId).subscribe({
      next: (detail) => {
        this.detail.set(detail);
        this.loading.set(false);
      },
      error: (exception: unknown) => {
        this.error.set(errorMessage(exception));
        this.loading.set(false);
      },
    });
  }

  protected customerLabel(customerId: string): string {
    const customer = this.customers().find((item) => item.customerId === customerId);
    if (!customer) {
      return '—';
    }
    return customer.name ? `${customer.name} (${customer.email})` : customer.email;
  }

  protected cancellationLabel(reason: string | null): string {
    if (reason === 'PAYMENT_TIMEOUT') {
      return 'истекло время ожидания оплаты';
    }
    return reason || 'причина не указана';
  }

  protected cardLabel(brand: string | null, last4: string | null): string {
    if (!brand && !last4) {
      return '—';
    }
    return `${formatCardBrand(brand)}${last4 ? ' •••• ' + last4 : ''}`;
  }

  protected statusLabel(status: string): string {
    return orderStatusLabel(status);
  }

  protected statusClass(status: string): string {
    return orderStatusClass(status);
  }

  protected paymentStatusLabel(status: string): string {
    return paymentStatusLabel(status);
  }

  protected paymentStatusClass(status: string): string {
    return paymentStatusClass(status);
  }

  protected notificationStatusLabel(status: string): string {
    return notificationStatusLabel(status);
  }

  protected notificationStatusClass(status: string): string {
    return notificationStatusClass(status);
  }

  protected typeLabel(type: string): string {
    return notificationTypeLabel(type);
  }

  protected money(amount: number, currency: string): string {
    return formatMoney(amount, currency);
  }

  protected date(value: string | null): string {
    return formatDateTime(value);
  }
}
