import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { catchError, forkJoin, map, of } from 'rxjs';

import { AdminService } from '../../core/admin.service';
import { MediaService } from '../../core/media.service';

interface OverviewStats {
  products: number | null;
  orders: number | null;
  payments: number | null;
  manualQueue: number | null;
  paymentConflicts: number | null;
  notifications: number | null;
  banners: number | null;
  customers: number | null;
  sellers: number | null;
}

type StatKey = keyof OverviewStats;

@Component({
  selector: 'app-admin-overview-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Обзор админки</h1>
        <p>Сводка по разделам.</p>
      </div>
    </div>

    <div class="product-grid">
      <a class="card product-card" routerLink="/admin/products">
        <span class="badge badge-accent">Каталог</span>
        <h3>Товары и склад</h3>
        <p class="description">Управление товарами, остатками и корректировками.</p>
        <span class="muted small">Всего товаров: {{ statValue('products') }}</span>
      </a>
      <a class="card product-card" routerLink="/admin/orders">
        <span class="badge badge-accent">Заказы</span>
        <h3>Заказы</h3>
        <p class="description">Список всех заказов и детали с платежом и уведомлениями.</p>
        <span class="muted small">Всего заказов: {{ statValue('orders') }}</span>
      </a>
      <a class="card product-card" routerLink="/admin/payments">
        <span class="badge badge-accent">Платежи</span>
        <h3>Платежи и сверка</h3>
        <p class="description">Платежи и ручная сверка оператором.</p>
        <span class="muted small">
          Платежей: {{ statValue('payments') }} · в ручной сверке: {{ statValue('manualQueue') }}
        </span>
      </a>
      <a class="card product-card" routerLink="/admin/payment-conflicts">
        <span class="badge badge-accent">Платежи</span>
        <h3>Конфликты платежей</h3>
        <p class="description">Расхождения по результатам оплат и их ручное закрытие оператором.</p>
        <span class="muted small">Открытых конфликтов: {{ statValue('paymentConflicts') }}</span>
      </a>
      <a class="card product-card" routerLink="/admin/notifications">
        <span class="badge badge-accent">Уведомления</span>
        <h3>Журнал уведомлений</h3>
        <p class="description">Журнал уведомлений покупателям.</p>
        <span class="muted small">Всего уведомлений: {{ statValue('notifications') }}</span>
      </a>
      <a class="card product-card" routerLink="/admin/banners">
        <span class="badge badge-accent">Баннеры</span>
        <h3>Баннеры</h3>
        <p class="description">Баннеры на главной странице каталога.</p>
        <span class="muted small">Всего баннеров: {{ statValue('banners') }}</span>
      </a>
      <a class="card product-card" routerLink="/admin/customers">
        <span class="badge badge-accent">Клиенты</span>
        <h3>Клиенты</h3>
        <p class="description">Справочник покупателей.</p>
        <span class="muted small">Всего клиентов: {{ statValue('customers') }}</span>
      </a>
      <a class="card product-card" routerLink="/admin/sellers">
        <span class="badge badge-accent">Продавцы</span>
        <h3>Продавцы</h3>
        <p class="description">Справочник продавцов.</p>
        <span class="muted small">Всего продавцов: {{ statValue('sellers') }}</span>
      </a>
    </div>
  `,
})
export class AdminOverviewPage implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly mediaService = inject(MediaService);

  protected readonly stats = signal<OverviewStats | null>(null);

  ngOnInit(): void {
    forkJoin({
      products: this.admin
        .listProducts({ page: 0, size: 1 })
        .pipe(map((page) => page.totalElements), catchError(() => of(null))),
      orders: this.admin
        .listOrders({ page: 0, size: 1 })
        .pipe(map((page) => page.totalElements), catchError(() => of(null))),
      payments: this.admin
        .listPayments({ page: 0, size: 1 })
        .pipe(map((page) => page.totalElements), catchError(() => of(null))),
      manualQueue: this.admin
        .manualQueue(200)
        .pipe(map((items) => items.length), catchError(() => of(null))),
      paymentConflicts: this.admin
        .listPaymentConflicts({ resolved: false, page: 0, size: 1 })
        .pipe(map((page) => page.totalElements), catchError(() => of(null))),
      notifications: this.admin
        .listNotifications({ page: 0, size: 1 })
        .pipe(map((page) => page.totalElements), catchError(() => of(null))),
      banners: this.mediaService
        .listAdminBanners()
        .pipe(map((items) => items.length), catchError(() => of(null))),
      customers: this.admin
        .listCustomers({ page: 0, size: 1 })
        .pipe(map((page) => page.totalElements), catchError(() => of(null))),
      sellers: this.admin
        .listSellers({ page: 0, size: 1 })
        .pipe(map((page) => page.totalElements), catchError(() => of(null))),
    }).subscribe((stats) => this.stats.set(stats));
  }

  protected statValue(key: StatKey): string {
    const stats = this.stats();
    if (!stats) {
      return '…';
    }
    const value = stats[key];
    return value === null ? '—' : String(value);
  }
}
