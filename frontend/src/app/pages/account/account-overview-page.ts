import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';

import { errorMessage, formatDateTime, formatMoney } from '../../core/api.utils';
import { OrderSummary } from '../../core/models/api.models';
import { NotificationsService } from '../../core/notifications.service';
import { OrdersService } from '../../core/orders.service';
import { SessionService } from '../../core/session.service';
import { orderStatusClass, orderStatusLabel } from '../../core/status.utils';
import { WalletService } from '../../core/wallet.service';

@Component({
  selector: 'app-account-overview-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack">
      @if (error()) {
        <div class="alert alert-error">{{ error() }}</div>
      }

      @if (loading()) {
        <div class="skeleton">Загружаем сводку кабинета…</div>
      } @else {
        @if (session.customer(); as customer) {
          <section class="card">
            <div class="card-title-row">
              <div class="row">
                @if (customer.avatar) {
                  <img class="avatar-md" [src]="customer.avatar.thumbUrl" [alt]="customer.name || customer.email" />
                }
                <div>
                  <h2>{{ customer.name || 'Покупатель' }}</h2>
                  <span class="muted small">{{ customer.email }}</span>
                </div>
              </div>
              <a class="btn btn-secondary btn-sm" routerLink="/account/profile">Редактировать профиль</a>
            </div>
            <div class="muted small">С нами с {{ date(customer.createdAt) }}</div>
          </section>
        }

        <div class="stat-grid">
          <a class="card stat-card" routerLink="/account/orders">
            <span class="stat-label">Всего заказов</span>
            <strong class="stat-value">{{ totalOrders() }}</strong>
            <span class="muted small">Открыть историю заказов</span>
          </a>
          <a class="card stat-card" routerLink="/account/orders">
            <span class="stat-label">В ожидании оплаты</span>
            <strong class="stat-value">{{ pendingOrders() }}</strong>
            <span class="muted small">Заказы со статусом PENDING</span>
          </a>
          <a class="card stat-card" routerLink="/account/notifications">
            <span class="stat-label">Непрочитанные уведомления</span>
            <strong class="stat-value">{{ unreadNotifications() }}</strong>
            <span class="muted small">Перейти в ленту</span>
          </a>
          <a class="card stat-card" routerLink="/account/wallet">
            <span class="stat-label">Сохранённые карты</span>
            <strong class="stat-value">{{ cardsCount() }}</strong>
            <span class="muted small">Управлять кошельком</span>
          </a>
        </div>

        <section class="card">
          <div class="card-title-row">
            <h2>Последние заказы</h2>
            <a class="small" routerLink="/account/orders">Все заказы</a>
          </div>
          @if (recentOrders().length === 0) {
            <p class="muted small">Заказов пока нет.</p>
          } @else {
            <div class="list">
              @for (order of recentOrders(); track order.id) {
                <a class="list-card card-flat order-link" [routerLink]="['/account/orders', order.id]">
                  <div>
                    <div class="row">
                      <strong>Заказ {{ order.id.slice(0, 8) }}</strong>
                      <span [class]="statusClass(order.status)">{{ statusLabel(order.status) }}</span>
                    </div>
                    <div class="muted small">{{ date(order.createdAt) }} · {{ order.currency }}</div>
                  </div>
                  <span class="price">{{ money(order.totalAmount, order.currency) }}</span>
                </a>
              }
            </div>
          }
        </section>
      }
    </div>
  `,
})
export class AccountOverviewPage implements OnInit {
  private readonly ordersService = inject(OrdersService);
  private readonly notificationsService = inject(NotificationsService);
  private readonly walletService = inject(WalletService);
  protected readonly session = inject(SessionService);

  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly totalOrders = signal(0);
  protected readonly pendingOrders = signal(0);
  protected readonly unreadNotifications = signal(0);
  protected readonly cardsCount = signal(0);
  protected readonly recentOrders = signal<OrderSummary[]>([]);

  ngOnInit(): void {
    forkJoin({
      all: this.ordersService.list({ page: 0, size: 1 }),
      pending: this.ordersService.list({ page: 0, size: 1, status: 'PENDING' }),
      recent: this.ordersService.list({ page: 0, size: 5 }),
      unread: this.notificationsService.list({ page: 0, size: 1, unread: true }),
      cards: this.walletService.list(),
    }).subscribe({
      next: ({ all, pending, recent, unread, cards }) => {
        this.totalOrders.set(all.totalElements);
        this.pendingOrders.set(pending.totalElements);
        this.recentOrders.set(recent.items);
        this.unreadNotifications.set(unread.totalElements);
        this.cardsCount.set(cards.length);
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
