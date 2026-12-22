import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';

import { errorMessage, formatDateTime, formatMoney } from '../../core/api.utils';
import { SellerOrderSummary, SellerRevenueCurrency } from '../../core/models/api.models';
import { SellerService } from '../../core/seller.service';
import { orderStatusClass, orderStatusLabel } from '../../core/status.utils';

@Component({
  selector: 'app-seller-overview-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack">
      @if (error()) {
        <div class="alert alert-error">{{ error() }}</div>
      }

      @if (loading()) {
        <div class="skeleton">Загружаем сводку продавца…</div>
      } @else {
        <section class="card">
          <div class="card-title-row">
            <h2>Выручка и заказы</h2>
            <a class="small" routerLink="/seller/orders">Все заказы</a>
          </div>
          @if (revenue().length === 0) {
            <p class="muted small">
              Выручка появится после первых подтверждённых заказов.
            </p>
          } @else {
            <div class="stat-grid">
              @for (item of revenue(); track item.currency) {
                <div class="card stat-card">
                  <span class="stat-label">Подтверждённая выручка · {{ item.currency }}</span>
                  <strong class="stat-value">{{ money(item.confirmedRevenue, item.currency) }}</strong>
                  <span class="muted small">Заказов: {{ item.confirmedOrders }}</span>
                  <span class="muted small">
                    В ожидании: {{ money(item.pendingAmount, item.currency) }} ({{ item.pendingOrders }})
                  </span>
                  <span class="muted small">Отменено заказов: {{ item.cancelledOrders }}</span>
                </div>
              }
            </div>
          }
        </section>

        <div class="stat-grid">
          <a class="card stat-card" routerLink="/seller/products">
            <span class="stat-label">Всего товаров</span>
            <strong class="stat-value">{{ totalProducts() }}</strong>
            <span class="muted small">Открыть каталог продавца</span>
          </a>
          <a class="card stat-card" routerLink="/seller/products">
            <span class="stat-label">Активных товаров</span>
            <strong class="stat-value">{{ activeProducts() }}</strong>
            <span class="muted small">Доступны покупателям</span>
          </a>
          <a class="card stat-card" routerLink="/seller/products">
            <span class="stat-label">Неактивных товаров</span>
            <strong class="stat-value">{{ inactiveProducts() }}</strong>
            <span class="muted small">Скрыты из витрины</span>
          </a>
          <a class="card stat-card" routerLink="/seller/orders">
            <span class="stat-label">Всего заказов с товарами</span>
            <strong class="stat-value">{{ totalOrders() }}</strong>
            <span class="muted small">Включая отменённые</span>
          </a>
        </div>

        <section class="card">
          <div class="card-title-row">
            <h2>Последние заказы</h2>
            <a class="small" routerLink="/seller/orders">Все заказы</a>
          </div>
          @if (recentOrders().length === 0) {
            <p class="muted small">Заказов с вашими товарами пока нет.</p>
          } @else {
            <div class="list">
              @for (order of recentOrders(); track order.orderId) {
                <a class="list-card card-flat order-link" [routerLink]="['/seller/orders', order.orderId]">
                  <div>
                    <div class="row">
                      <strong>Заказ {{ order.orderId.slice(0, 8) }}</strong>
                      <span [class]="statusClass(order.status)">{{ statusLabel(order.status) }}</span>
                    </div>
                    <div class="muted small">
                      {{ date(order.createdAt) }} · позиций: {{ order.itemCount }} · товаров: {{ order.totalQuantity }}
                    </div>
                  </div>
                  <span class="price">{{ money(order.sellerTotalAmount, order.currency) }}</span>
                </a>
              }
            </div>
          }
        </section>
      }
    </div>
  `,
})
export class SellerOverviewPage implements OnInit {
  private readonly sellerService = inject(SellerService);

  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly revenue = signal<SellerRevenueCurrency[]>([]);
  protected readonly totalProducts = signal(0);
  protected readonly activeProducts = signal(0);
  protected readonly inactiveProducts = signal(0);
  protected readonly totalOrders = signal(0);
  protected readonly recentOrders = signal<SellerOrderSummary[]>([]);

  ngOnInit(): void {
    forkJoin({
      revenue: this.sellerService.getRevenue(),
      allProducts: this.sellerService.listProducts({ page: 0, size: 1 }),
      activeProducts: this.sellerService.listProducts({ page: 0, size: 1, active: true }),
      inactiveProducts: this.sellerService.listProducts({ page: 0, size: 1, active: false }),
      orders: this.sellerService.listOrders({ page: 0, size: 1 }),
      recentOrders: this.sellerService.listOrders({ page: 0, size: 5 }),
    }).subscribe({
      next: (result) => {
        this.revenue.set(result.revenue.items);
        this.totalProducts.set(result.allProducts.totalElements);
        this.activeProducts.set(result.activeProducts.totalElements);
        this.inactiveProducts.set(result.inactiveProducts.totalElements);
        this.totalOrders.set(result.orders.totalElements);
        this.recentOrders.set(result.recentOrders.items);
        this.loading.set(false);
      },
      error: (exception: unknown) => {
        this.error.set(errorMessage(exception));
        this.loading.set(false);
      },
    });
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
