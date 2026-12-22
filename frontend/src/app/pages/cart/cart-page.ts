import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  errorMessage,
  formatCardBrand,
  formatExpiry,
  formatMoney,
  newIdempotencyKey,
} from '../../core/api.utils';
import { CartLine, CartService } from '../../core/cart.service';
import { PaymentMethod } from '../../core/models/api.models';
import { OrdersService } from '../../core/orders.service';
import { SessionService } from '../../core/session.service';
import { WalletService } from '../../core/wallet.service';

const MAX_QUANTITY = 999;

@Component({
  selector: 'app-cart-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Корзина и оформление</h1>
      </div>
    </div>

    @if (cart.error(); as cartError) {
      <div class="alert alert-error" style="margin-bottom: 14px">
        <div class="row">
          <span>{{ cartError }}</span>
          <button
            class="btn btn-secondary btn-sm"
            type="button"
            [disabled]="cart.loading() || cart.busy()"
            (click)="reloadCart()"
          >
            Обновить
          </button>
          <button class="btn btn-ghost btn-sm" type="button" (click)="cart.dismissError()">Скрыть</button>
        </div>
      </div>
    }

    @if (cart.loading()) {
      <div class="skeleton">Загрузка корзины…</div>
    } @else if (cart.isEmpty() && !cart.error()) {
      <div class="empty-state">
        <p>Корзина пуста.</p>
        <a class="btn" routerLink="/">Перейти в каталог</a>
      </div>
    } @else if (!cart.isEmpty()) {
      <div class="cart-layout">
        <section class="card">
          <div class="card-title-row">
            <h2>Товары</h2>
            <div class="row">
              <span class="muted small">{{ cart.totalQuantity() }} шт.</span>
              <button
                class="btn btn-ghost btn-sm"
                type="button"
                [disabled]="cart.busy()"
                (click)="clearCart()"
              >
                Очистить
              </button>
            </div>
          </div>

          @for (line of cart.items(); track line.productId) {
            <div class="cart-line">
              <div>
                <div class="row">
                  @if (line.image) {
                    <img class="cart-thumb" [src]="line.image.thumbUrl" [alt]="line.name" loading="lazy" />
                  } @else {
                    <div class="cart-thumb cart-thumb-fallback">{{ line.name.slice(0, 1) }}</div>
                  }
                  <strong>{{ line.name }}</strong>
                  @if (!line.available) {
                    <span class="badge badge-danger">Недоступно</span>
                  }
                </div>
                @if (line.unitPrice !== null) {
                  <div class="muted small">{{ money(line.unitPrice, line.currency) }} за шт.</div>
                }
                @if (!line.available) {
                  <div class="muted small">{{ unavailableReason(line) }}</div>
                }
              </div>
              <div class="row">
                <div class="quantity-control">
                  <button
                    class="btn btn-secondary btn-sm"
                    type="button"
                    [disabled]="cart.busy() || !canChangeQuantity(line)"
                    (click)="changeQuantity(line, -1)"
                  >
                    −
                  </button>
                  <span class="quantity-value">{{ line.quantity }}</span>
                  <button
                    class="btn btn-secondary btn-sm"
                    type="button"
                    [disabled]="cart.busy() || !canChangeQuantity(line) || line.quantity >= maxQuantity"
                    (click)="changeQuantity(line, 1)"
                  >
                    +
                  </button>
                </div>
                @if (line.lineTotal !== null) {
                  <strong>{{ money(line.lineTotal, line.currency) }}</strong>
                } @else {
                  <span class="muted small">не входит в сумму</span>
                }
                <button
                  class="btn btn-ghost btn-sm"
                  type="button"
                  [disabled]="cart.busy()"
                  (click)="remove(line)"
                >
                  Удалить
                </button>
              </div>
            </div>
          }
        </section>

        <aside class="card stack">
          <h2>Итого</h2>
          <div class="summary-row">
            <span class="muted">Товаров</span>
            <span>{{ cart.totalQuantity() }} шт.</span>
          </div>
          <div class="summary-row summary-total">
            <span>К оплате</span>
            <span>{{ money(cart.totalAmount(), cart.currency()) }}</span>
          </div>

          @if (cart.hasUnavailableItems()) {
            <div class="alert alert-info">
              Недоступные товары не входят в сумму заказа. Измените количество или удалите их, чтобы оформить заказ.
            </div>
          }

          @if (!session.customer()) {
            <div class="alert alert-info">
              Для оформления заказа войдите или зарегистрируйтесь.
            </div>
            <div class="row">
              <a class="btn" [routerLink]="['/login']" [queryParams]="{ returnUrl: '/cart' }">Войти</a>
              <a class="btn btn-secondary" [routerLink]="['/register']" [queryParams]="{ returnUrl: '/cart' }">
                Регистрация
              </a>
            </div>
          } @else {
            @if (error()) {
              <div class="alert alert-error">{{ error() }}</div>
            }

            <div class="form-field">
              <label for="cart-card">Карта для оплаты</label>
              @if (loadingMethods()) {
                <div class="skeleton">Загрузка карт…</div>
              } @else if (methods().length === 0) {
                <div class="alert alert-info">
                  Нет активной карты. <a routerLink="/account/wallet">Привяжите карту в кошельке</a>.
                </div>
              } @else {
                <select
                  id="cart-card"
                  class="select"
                  [value]="selectedMethodId() ?? ''"
                  (change)="onMethodChange($event)"
                >
                  @for (method of methods(); track method.id) {
                    <option [value]="method.id" [selected]="method.id === selectedMethodId()">
                      {{ brand(method.brand) }} •••• {{ method.last4 }} · {{ expiry(method.expMonth, method.expYear) }}{{ method.isDefault ? ' · основная' : '' }}
                    </option>
                  }
                </select>
                <span class="muted small">
                  <a routerLink="/account/wallet">Управлять картами</a>
                </span>
              }
            </div>

            <button
              class="btn"
              type="button"
              [disabled]="
                checkoutInProgress() ||
                cart.busy() ||
                cart.loading() ||
                cart.hasUnavailableItems() ||
                !cart.hasAvailableItems() ||
                loadingMethods() ||
                !selectedMethodId() ||
                methods().length === 0
              "
              (click)="checkout()"
            >
              {{ checkoutInProgress() ? 'Создаём заказ…' : 'Оформить заказ' }}
            </button>
            <p class="muted small">
              После оформления откроется страница статуса заказа.
            </p>
          }
        </aside>
      </div>
    }
  `,
})
export class CartPage implements OnInit {
  protected readonly cart = inject(CartService);
  protected readonly session = inject(SessionService);
  protected readonly maxQuantity = MAX_QUANTITY;
  private readonly walletService = inject(WalletService);
  private readonly ordersService = inject(OrdersService);
  private readonly router = inject(Router);

  protected readonly methods = signal<PaymentMethod[]>([]);
  protected readonly loadingMethods = signal(false);
  protected readonly selectedMethodId = signal<string | null>(null);
  protected readonly checkoutInProgress = signal(false);
  protected readonly error = signal<string | null>(null);

  private checkoutAttemptKey: string | null = null;

  ngOnInit(): void {
    this.cart.syncSession();
    if (!this.cart.loading()) {
      this.cart.reload();
    }
    this.session.ensureCustomer().subscribe((authenticated) => {
      this.cart.syncSession();
      if (authenticated) {
        this.loadPaymentMethods();
      }
    });
  }

  private loadPaymentMethods(): void {
    this.loadingMethods.set(true);
    this.walletService.list().subscribe({
      next: (methods) => {
        const active = methods.filter((method) => method.status === 'ACTIVE');
        this.methods.set(active);
        const current = this.selectedMethodId();
        if (!current || !active.some((method) => method.id === current)) {
          this.selectedMethodId.set(
            (active.find((method) => method.isDefault) ?? active[0])?.id ?? null,
          );
        }
        this.loadingMethods.set(false);
      },
      error: (exception: unknown) => {
        this.error.set(errorMessage(exception));
        this.loadingMethods.set(false);
      },
    });
  }

  protected onMethodChange(event: Event): void {
    this.selectedMethodId.set((event.target as HTMLSelectElement).value);
    this.error.set(null);
    this.resetAttemptKey();
  }

  protected changeQuantity(line: CartLine, delta: number): void {
    if (this.cart.busy() || !this.canChangeQuantity(line)) {
      return;
    }
    this.error.set(null);
    this.cart.setQuantity(line.productId, line.quantity + delta);
    this.resetAttemptKey();
  }

  protected remove(line: CartLine): void {
    if (this.cart.busy()) {
      return;
    }
    this.error.set(null);
    this.cart.remove(line.productId);
    this.resetAttemptKey();
  }

  protected clearCart(): void {
    if (this.cart.busy()) {
      return;
    }
    this.error.set(null);
    this.cart.clear();
    this.resetAttemptKey();
  }

  protected reloadCart(): void {
    this.error.set(null);
    this.cart.reload();
    this.resetAttemptKey();
  }

  protected canChangeQuantity(line: CartLine): boolean {
    return line.available || line.unavailableReason === 'insufficient_stock';
  }

  protected unavailableReason(line: CartLine): string {
    switch (line.unavailableReason) {
      case 'product_not_found':
        return 'Товар не найден в каталоге';
      case 'product_inactive':
        return 'Товар снят с продажи';
      case 'out_of_stock':
        return 'Нет в наличии';
      case 'insufficient_stock':
        return line.availableQuantity !== null
          ? `Недостаточно на складе: доступно ${line.availableQuantity} шт.`
          : 'Недостаточно на складе';
      case 'currency_conflict':
        return 'Товар в другой валюте — удалите его из корзины';
      default:
        return 'Товар недоступен';
    }
  }

  protected checkout(): void {
    const paymentMethodId = this.selectedMethodId();
    if (
      !paymentMethodId ||
      this.cart.isEmpty() ||
      this.cart.loading() ||
      this.cart.busy() ||
      this.cart.hasUnavailableItems() ||
      !this.cart.hasAvailableItems() ||
      this.checkoutInProgress()
    ) {
      return;
    }
    this.error.set(null);
    this.checkoutInProgress.set(true);
    if (!this.checkoutAttemptKey) {
      this.checkoutAttemptKey = newIdempotencyKey('order');
    }
    const key = this.checkoutAttemptKey;
    this.ordersService
      .create(
        {
          paymentMethodId,
          currency: this.cart.currency(),
          items: this.cart.items().map((line) => ({
            productId: line.productId,
            quantity: line.quantity,
          })),
        },
        key,
      )
      .subscribe({
        next: ({ order, created }) => {
          this.checkoutInProgress.set(false);
          this.checkoutAttemptKey = null;
          if (created) {
            this.cart.resetAfterOrder();
          } else {
            // BFF не очищает корзину при идемпотентном повторе (`200`):
            // подтягиваем актуальное состояние, чтобы не потерять новые товары.
            this.cart.reload();
          }
          void this.router.navigate(['/account/orders', order.id]);
        },
        error: (exception: unknown) => {
          this.checkoutInProgress.set(false);
          this.error.set(errorMessage(exception));
        },
      });
  }

  protected money(amount: number | null | undefined, currency: string | null | undefined): string {
    return formatMoney(amount, currency);
  }

  protected brand(value: string): string {
    return formatCardBrand(value);
  }

  protected expiry(month: number, year: number): string {
    return formatExpiry(month, year);
  }

  private resetAttemptKey(): void {
    this.checkoutAttemptKey = null;
  }
}
