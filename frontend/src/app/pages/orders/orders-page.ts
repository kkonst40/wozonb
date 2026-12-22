import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { errorMessage, formatDateTime, formatMoney } from '../../core/api.utils';
import { OrderSummary } from '../../core/models/api.models';
import { OrdersService } from '../../core/orders.service';
import { orderStatusClass, orderStatusLabel } from '../../core/status.utils';

@Component({
  selector: 'app-orders-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Мои заказы</h1>
        <p>Ваши заказы и статусы оплаты.</p>
      </div>
      <a class="btn btn-secondary" routerLink="/">В каталог</a>
    </div>

    <div class="filters">
      <div class="form-field">
        <label for="orders-status">Статус</label>
        <select id="orders-status" class="select" [value]="status()" (change)="onStatusChange($event)">
          <option value="">Все статусы</option>
          <option value="PENDING">Ожидает оплаты</option>
          <option value="CONFIRMED">Подтверждён</option>
          <option value="CANCELLED">Отменён</option>
        </select>
      </div>
    </div>

    @if (loading()) {
      <div class="skeleton">Загрузка заказов…</div>
    } @else if (error()) {
      <div class="alert alert-error">{{ error() }}</div>
    } @else if (orders().length === 0) {
      <div class="empty-state">
        <p>Заказов пока нет.</p>
        <a class="btn" routerLink="/">Перейти в каталог</a>
      </div>
    } @else {
      <div class="list">
        @for (order of orders(); track order.id) {
          <article class="card list-card">
            <div>
              <div class="row">
                <strong>Заказ {{ order.id.slice(0, 8) }}</strong>
                <span [class]="statusClass(order.status)">{{ statusLabel(order.status) }}</span>
              </div>
              <div class="muted small">
                {{ date(order.createdAt) }} · {{ order.currency }}
              </div>
            </div>
            <div class="row">
              <span class="price">{{ money(order.totalAmount, order.currency) }}</span>
              <a class="btn btn-secondary btn-sm" [routerLink]="['/account/orders', order.id]">Детали</a>
            </div>
          </article>
        }
      </div>

      <div class="pagination">
        <button class="btn btn-secondary btn-sm" type="button" [disabled]="page() <= 0" (click)="load(page() - 1)">
          Назад
        </button>
        <span class="muted small">Страница {{ page() + 1 }} из {{ totalPages() || 1 }}</span>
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
export class OrdersPage implements OnInit {
  private readonly ordersService = inject(OrdersService);

  protected readonly orders = signal<OrderSummary[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly page = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly status = signal('');

  ngOnInit(): void {
    this.load(0);
  }

  protected load(page: number): void {
    this.loading.set(true);
    this.error.set(null);
    this.ordersService
      .list({ page, size: 10, status: this.status() || undefined })
      .subscribe({
        next: (result) => {
          this.orders.set(result.items);
          this.page.set(result.page);
          this.totalPages.set(result.totalPages);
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

