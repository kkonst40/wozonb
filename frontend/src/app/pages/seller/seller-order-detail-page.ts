import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';

import { errorMessage, formatDateTime, formatMoney } from '../../core/api.utils';
import { SellerOrderDetail } from '../../core/models/api.models';
import { SellerService } from '../../core/seller.service';
import { orderStatusClass, orderStatusLabel } from '../../core/status.utils';

@Component({
  selector: 'app-seller-order-detail-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="row" style="margin-bottom: 14px">
      <a class="btn btn-ghost btn-sm" routerLink="/seller/orders">← К заказам продавца</a>
    </div>

    @if (loading() && !detail()) {
      <div class="skeleton">Загружаем заказ…</div>
    } @else if (error() && !detail()) {
      <div class="alert alert-error">{{ error() }}</div>
    } @else if (detail(); as data) {
      <div class="page-header">
        <div>
          <h1>Заказ {{ data.orderId.slice(0, 8) }}</h1>
        </div>
        <div class="row">
          <span [class]="statusClass(data.status)">{{ statusLabel(data.status) }}</span>
          <span class="muted small">{{ date(data.createdAt) }}</span>
        </div>
      </div>

      @if (error()) {
        <div class="alert alert-error" style="margin-bottom: 14px">{{ error() }}</div>
      }
      @if (data.cancellationReason === 'PAYMENT_TIMEOUT') {
        <div class="alert alert-error" style="margin-bottom: 14px">
          Заказ отменён: истекло время ожидания оплаты.
        </div>
      }

      <div class="cart-layout">
        <section class="card">
          <div class="card-title-row">
            <h2>Ваши позиции в заказе</h2>
            <span class="muted small">Позиций: {{ data.itemCount }} · единиц: {{ data.totalQuantity }}</span>
          </div>

          @for (item of data.items; track item.lineNumber) {
            <div class="cart-line">
              <div>
                <strong>{{ item.productName }}</strong>
              </div>
              <div class="row">
                <span>{{ item.quantity }} × {{ money(item.unitPrice, data.currency) }}</span>
                <strong>{{ money(item.lineTotal, data.currency) }}</strong>
              </div>
            </div>
          }

          <div class="summary-row summary-total" style="margin-top: 14px">
            <span>Ваша сумма</span>
            <span>{{ money(data.sellerTotalAmount, data.currency) }}</span>
          </div>
        </section>

        <aside class="stack">
          <section class="card stack">
            <h2>Сводка</h2>
            <dl class="kv">
              <dt>Статус заказа</dt>
              <dd>{{ statusLabel(data.status) }}</dd>
              <dt>Валюта</dt>
              <dd>{{ data.currency }}</dd>
              <dt>Создан</dt>
              <dd>{{ date(data.createdAt) }}</dd>
              <dt>Ваша сумма</dt>
              <dd>{{ money(data.sellerTotalAmount, data.currency) }}</dd>
            </dl>
            <p class="muted small" style="margin: 0">
              Выручка учитывается в обзоре после подтверждения заказа.
            </p>
          </section>
        </aside>
      </div>
    }
  `,
})
export class SellerOrderDetailPage implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly sellerService = inject(SellerService);

  protected readonly detail = signal<SellerOrderDetail | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);

  ngOnInit(): void {
    const orderId = this.route.snapshot.paramMap.get('orderId');
    if (!orderId) {
      this.error.set('Заказ не указан');
      this.loading.set(false);
      return;
    }
    this.sellerService.getOrder(orderId).subscribe({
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
