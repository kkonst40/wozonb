import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { catchError, of } from 'rxjs';

import { errorMessage, formatDateTime, formatMoney } from '../../core/api.utils';
import { AdminService } from '../../core/admin.service';
import { Customer, OrderSummary } from '../../core/models/api.models';
import { orderStatusClass, orderStatusLabel } from '../../core/status.utils';

@Component({
  selector: 'app-admin-orders-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Заказы</h1>
        <p>Список всех заказов и детали с платежом и уведомлениями.</p>
      </div>
    </div>

    <div class="filters">
      <div class="form-field">
        <label for="admin-orders-status">Статус</label>
        <select id="admin-orders-status" class="select" [value]="status()" (change)="onStatusChange($event)">
          <option value="">Все статусы</option>
          <option value="PENDING">Ожидает оплаты</option>
          <option value="CONFIRMED">Подтверждён</option>
          <option value="CANCELLED">Отменён</option>
        </select>
      </div>
      <div class="form-field">
        <label for="admin-orders-customer">Клиент</label>
        <select id="admin-orders-customer" class="select" [value]="customerId()" (change)="onCustomerChange($event)">
          <option value="">Все клиенты</option>
          @for (customer of customers(); track customer.customerId) {
            <option [value]="customer.customerId">{{ customerOption(customer) }}</option>
          }
        </select>
      </div>
    </div>

    @if (loading()) {
      <div class="skeleton">Загружаем заказы…</div>
    } @else if (error()) {
      <div class="alert alert-error">{{ error() }}</div>
    } @else if (orders().length === 0) {
      <div class="empty-state">Заказов не найдено.</div>
    } @else {
      <div class="list">
        @for (order of orders(); track order.id) {
          <article class="card list-card">
            <div>
              <div class="row">
                <strong>Заказ {{ order.id.slice(0, 8) }}</strong>
                <span [class]="statusClass(order.status)">{{ statusLabel(order.status) }}</span>
              </div>
              <div class="muted small" style="margin-top: 4px">
                {{ date(order.createdAt) }} · клиент: {{ customerLabel(order.customerId) }}
              </div>
              @if (order.status === 'CANCELLED') {
                <div class="muted small">Причина отмены: {{ cancellationLabel(order.cancellationReason) }}</div>
              }
            </div>
            <div class="row">
              <span class="price">{{ money(order.totalAmount, order.currency) }}</span>
              <a class="btn btn-secondary btn-sm" [routerLink]="['/admin/orders', order.id]">Детали</a>
            </div>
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
export class AdminOrdersPage implements OnInit {
  private readonly admin = inject(AdminService);

  protected readonly orders = signal<OrderSummary[]>([]);
  protected readonly customers = signal<Customer[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly page = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly totalElements = signal(0);
  protected readonly status = signal('');
  protected readonly customerId = signal('');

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
    this.admin
      .listOrders({
        page,
        size: 10,
        status: this.status() || null,
        customerId: this.customerId() || null,
      })
      .subscribe({
        next: (result) => {
          this.orders.set(result.items);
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

  protected onStatusChange(event: Event): void {
    this.status.set((event.target as HTMLSelectElement).value);
    this.load(0);
  }

  protected onCustomerChange(event: Event): void {
    this.customerId.set((event.target as HTMLSelectElement).value);
    this.load(0);
  }

  protected customerOption(customer: Customer): string {
    return customer.name ? `${customer.name} (${customer.email})` : customer.email;
  }

  protected customerLabel(customerId: string): string {
    const customer = this.customers().find((item) => item.customerId === customerId);
    return customer ? this.customerOption(customer) : '—';
  }

  protected cancellationLabel(reason: string | null): string {
    if (reason === 'PAYMENT_TIMEOUT') {
      return 'Истекло время ожидания оплаты';
    }
    return reason || '—';
  }

  protected statusLabel(status: string): string {
    return orderStatusLabel(status);
  }

  protected statusClass(status: string): string {
    return orderStatusClass(status);
  }

  protected money(amount: number, currency: string): string {
    return formatMoney(amount, currency);
  }

  protected date(value: string): string {
    return formatDateTime(value);
  }
}
