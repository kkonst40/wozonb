import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { errorMessage, formatDateTime, formatMoney } from '../../core/api.utils';
import { SellerOrderSummary } from '../../core/models/api.models';
import { SellerService } from '../../core/seller.service';
import { orderStatusClass, orderStatusLabel } from '../../core/status.utils';

@Component({
  selector: 'app-seller-orders-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Заказы и выручка</h1>
        <p>Заказы с вашими товарами.</p>
      </div>
      <a class="btn btn-secondary" routerLink="/seller">← К обзору</a>
    </div>

    <div class="filters">
      <div class="form-field">
        <label for="seller-orders-status">Статус заказа</label>
        <select id="seller-orders-status" class="select" [value]="status()" (change)="onStatusChange($event)">
          <option value="">Все статусы</option>
          <option value="PENDING">Ожидает оплаты</option>
          <option value="CONFIRMED">Подтверждён</option>
          <option value="CANCELLED">Отменён</option>
        </select>
      </div>
    </div>

    @if (loading()) {
      <div class="skeleton">Загружаем заказы…</div>
    } @else if (error()) {
      <div class="alert alert-error">{{ error() }}</div>
    } @else if (orders().length === 0) {
      <div class="empty-state">Заказов с вашими товарами пока нет.</div>
    } @else {
      <div class="list">
        @for (order of orders(); track order.orderId) {
          <article class="card list-card">
            <div>
              <div class="row">
                <strong>Заказ {{ order.orderId.slice(0, 8) }}</strong>
                <span [class]="statusClass(order.status)">{{ statusLabel(order.status) }}</span>
              </div>
              <div class="muted small" style="margin-top: 4px">
                {{ date(order.createdAt) }} · ваших позиций: {{ order.itemCount }} · единиц товара:
                {{ order.totalQuantity }}
              </div>
            </div>
            <div class="row">
              <span class="price">{{ money(order.sellerTotalAmount, order.currency) }}</span>
              <a class="btn btn-secondary btn-sm" [routerLink]="['/seller/orders', order.orderId]">Детали</a>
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
export class SellerOrdersPage implements OnInit {
  private readonly sellerService = inject(SellerService);

  protected readonly orders = signal<SellerOrderSummary[]>([]);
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
    this.sellerService
      .listOrders({ page, size: 10, status: this.status() || null })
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
