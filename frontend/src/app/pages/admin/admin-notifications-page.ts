import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { catchError, of } from 'rxjs';

import { errorMessage, formatDateTime } from '../../core/api.utils';
import { AdminNotification, Customer } from '../../core/models/api.models';
import { AdminService } from '../../core/admin.service';
import {
  notificationStatusClass,
  notificationStatusLabel,
  notificationTypeLabel,
} from '../../core/status.utils';

@Component({
  selector: 'app-admin-notifications-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Уведомления</h1>
        <p>Журнал уведомлений покупателям.</p>
      </div>
    </div>

    <div class="filters">
      <div class="form-field">
        <label for="admin-notifications-customer">Клиент</label>
        <select
          id="admin-notifications-customer"
          class="select"
          [value]="customerId()"
          (change)="onCustomerChange($event)"
        >
          <option value="">Все клиенты</option>
          @for (customer of customers(); track customer.customerId) {
            <option [value]="customer.customerId">{{ customer.email }}</option>
          }
        </select>
      </div>
      <div class="form-field">
        <label for="admin-notifications-type">Тип</label>
        <select id="admin-notifications-type" class="select" [value]="type()" (change)="onTypeChange($event)">
          <option value="">Все типы</option>
          <option value="ORDER_CREATED">Заказ создан</option>
          <option value="PAYMENT_SUCCEEDED">Платёж прошёл</option>
          <option value="PAYMENT_FAILED">Платёж не прошёл</option>
          <option value="PAYMENT_TIMED_OUT">Платёж не подтверждён</option>
        </select>
      </div>
      <div class="form-field">
        <label for="admin-notifications-status">Статус доставки</label>
        <select id="admin-notifications-status" class="select" [value]="status()" (change)="onStatusChange($event)">
          <option value="">Все статусы</option>
          <option value="PENDING">В очереди</option>
          <option value="PROCESSING">Обрабатывается</option>
          <option value="ACCEPTED">Принято провайдером</option>
          <option value="SENT">Отправлено</option>
          <option value="FAILED">Ошибка</option>
        </select>
      </div>
      <div class="form-field">
        <label for="admin-notifications-read">Прочтение</label>
        <select id="admin-notifications-read" class="select" [value]="unread()" (change)="onUnreadChange($event)">
          <option value="">Все</option>
          <option value="unread">Непрочитанные</option>
          <option value="read">Прочитанные</option>
        </select>
      </div>
    </div>

    @if (loading()) {
      <div class="skeleton">Загружаем уведомления…</div>
    } @else if (error()) {
      <div class="alert alert-error">{{ error() }}</div>
    } @else if (notifications().length === 0) {
      <div class="empty-state">Уведомлений не найдено.</div>
    } @else {
      <div class="list">
        @for (item of notifications(); track item.id) {
          <article class="notification-item" [class.unread]="!item.readAt">
            <div class="row" style="justify-content: space-between">
              <div class="row">
                <strong>{{ item.subject }}</strong>
                <span class="badge badge-accent">{{ typeLabel(item.type) }}</span>
                <span [class]="statusClass(item.status)">{{ statusLabel(item.status) }}</span>
                @if (!item.readAt) {
                  <span class="badge">Не прочитано</span>
                }
              </div>
              <span class="muted small">{{ date(item.createdAt) }}</span>
            </div>
            <div class="muted small" style="margin-top: 6px">
              Получатель: {{ item.recipient }}
              @if (item.customerId) {
                · клиент: {{ customerLabel(item.customerId) }}
              }
              · заказ:
              <a [routerLink]="['/admin/orders', item.orderId]">Заказ {{ item.orderId.slice(0, 8) }}</a>
            </div>
            @if (item.body) {
              <p class="notification-body">{{ item.body }}</p>
            }
            @if (item.lastError) {
              <div class="alert alert-error" style="margin-top: 8px">
                Последняя ошибка: {{ item.lastError }}
              </div>
            }
            <details style="margin-top: 8px">
              <summary class="muted small">Дополнительные сведения</summary>
              <dl class="kv" style="margin-top: 8px">
                <dt>Канал</dt>
                <dd>{{ item.channel === 'EMAIL' ? 'Email' : item.channel }}</dd>
                <dt>Доставка</dt>
                <dd>{{ statusLabel(item.status) }}</dd>
                <dt>Попыток доставки</dt>
                <dd>{{ item.attemptCount }}</dd>
                <dt>Создано</dt>
                <dd>{{ date(item.createdAt) }}</dd>
                <dt>Принято</dt>
                <dd>{{ date(item.acceptedAt) }}</dd>
                <dt>Отправлено</dt>
                <dd>{{ date(item.sentAt) }}</dd>
                <dt>Прочитано</dt>
                <dd>{{ item.readAt ? date(item.readAt) : 'Не прочитано' }}</dd>
              </dl>
            </details>
          </article>
        }
      </div>

      <div class="pagination">
        <button class="btn btn-secondary btn-sm" type="button" [disabled]="page() <= 0" (click)="load(page() - 1)">
          Назад
        </button>
        <span class="muted small">Страница {{ page() + 1 }} из {{ totalPages() || 1 }} · всего {{ totalElements() }}</span>
        <button
          class="btn btn-secondary btn-sm"
          type="button"
          [disabled]="page() + 1 >= totalPages()"
          (click)="load(page() + 1)"
        >
          Вперёд
        </button>
      </div>
    }
  `,
})
export class AdminNotificationsPage implements OnInit {
  private readonly admin = inject(AdminService);

  protected readonly notifications = signal<AdminNotification[]>([]);
  protected readonly customers = signal<Customer[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly page = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly totalElements = signal(0);
  protected readonly customerId = signal('');
  protected readonly type = signal('');
  protected readonly status = signal('');
  protected readonly unread = signal('');

  ngOnInit(): void {
    this.admin
      .listAllCustomers()
      .pipe(catchError(() => of([])))
      .subscribe((customers) => this.customers.set(customers));
    this.load(0);
  }

  protected load(page: number): void {
    this.loading.set(true);
    this.error.set(null);
    const unread = this.unread() === '' ? undefined : this.unread() === 'unread';
    this.admin
      .listNotifications({
        page,
        size: 10,
        customerId: this.customerId() || null,
        type: this.type() || null,
        status: this.status() || null,
        unread,
      })
      .subscribe({
        next: (result) => {
          this.notifications.set(result.items);
          this.page.set(result.page);
          this.totalPages.set(result.totalPages);
          this.totalElements.set(result.totalElements);
          this.loading.set(false);
        },
        error: (exception: unknown) => {
          this.error.set(errorMessage(exception));
          this.loading.set(false);
        },
      });
  }

  protected onCustomerChange(event: Event): void {
    this.customerId.set((event.target as HTMLSelectElement).value);
    this.load(0);
  }

  protected onTypeChange(event: Event): void {
    this.type.set((event.target as HTMLSelectElement).value);
    this.load(0);
  }

  protected onStatusChange(event: Event): void {
    this.status.set((event.target as HTMLSelectElement).value);
    this.load(0);
  }

  protected onUnreadChange(event: Event): void {
    this.unread.set((event.target as HTMLSelectElement).value);
    this.load(0);
  }

  protected customerLabel(customerId: string): string {
    const customer = this.customers().find((item) => item.customerId === customerId);
    if (!customer) {
      return '—';
    }
    return customer.name ? `${customer.name} (${customer.email})` : customer.email;
  }

  protected statusLabel(status: string): string {
    return notificationStatusLabel(status);
  }

  protected statusClass(status: string): string {
    return notificationStatusClass(status);
  }

  protected typeLabel(type: string): string {
    return notificationTypeLabel(type);
  }

  protected date(value: string | null): string {
    return formatDateTime(value);
  }
}
