import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import {
  errorMessage,
  formatCardBrand,
  formatDateTime,
  formatExpiry,
  newIdempotencyKey,
} from '../../core/api.utils';
import { PaymentMethod } from '../../core/models/api.models';
import { PspHostedService } from '../../core/psp-hosted.service';
import { SessionService } from '../../core/session.service';
import { WalletService } from '../../core/wallet.service';

@Component({
  selector: 'app-wallet-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Кошелёк</h1>
      </div>
      <div class="row">
        @if (pendingBind() && !binding()) {
          <button class="btn btn-secondary btn-sm" type="button" (click)="resetPendingBind()">
            Другая карта
          </button>
        }
        <button class="btn" type="button" [disabled]="binding()" (click)="bindNewCard()">
          {{ binding() ? 'Открываем окно оплаты…' : pendingBind() ? 'Повторить привязку' : 'Привязать карту' }}
        </button>
      </div>
    </div>

    @if (error()) {
      <div class="alert alert-error" style="margin-bottom: 14px">
        <div class="row">
          <span>{{ error() }}</span>
          <button class="btn btn-secondary btn-sm" type="button" [disabled]="loading()" (click)="load()">
            Обновить
          </button>
        </div>
      </div>
    }
    @if (success()) {
      <div class="alert alert-success" style="margin-bottom: 14px">{{ success() }}</div>
    }

    @if (loading() && methods().length === 0) {
      <div class="skeleton">Загрузка карт…</div>
    } @else if (methods().length === 0 && !error()) {
      <div class="empty-state">
        <p>Сохранённых карт пока нет.</p>
        <p class="small">Нажмите «Привязать карту», чтобы добавить карту.</p>
      </div>
    } @else if (methods().length > 0) {
      <div class="list">
        @for (method of methods(); track method.id) {
          <article class="card list-card">
            <div class="card-visual">
              <div class="card-chip">{{ brand(method.brand).slice(0, 4) }}</div>
              <div>
                <div class="row">
                  <strong>{{ brand(method.brand) }} •••• {{ method.last4 }}</strong>
                  @if (method.isDefault) {
                    <span class="badge badge-accent">Основная</span>
                  }
                  <span
                    class="badge"
                    [class.badge-success]="method.status === 'ACTIVE'"
                    [class.badge-danger]="method.status === 'REVOKED'"
                    [class.badge-warning]="method.status !== 'ACTIVE' && method.status !== 'REVOKED'"
                  >
                    {{ statusLabel(method.status) }}
                  </span>
                </div>
                <div class="muted small">
                  Срок действия {{ expiry(method.expMonth, method.expYear) }} · добавлена {{ date(method.createdAt) }}
                  @if (method.revokedAt) {
                    · отозвана {{ date(method.revokedAt) }}
                  }
                </div>
              </div>
            </div>

            <div class="row">
              @if (method.status === 'ACTIVE' && !method.isDefault) {
                <button
                  class="btn btn-secondary btn-sm"
                  type="button"
                  [disabled]="busyId() !== null"
                  (click)="makeDefault(method)"
                >
                  Сделать основной
                </button>
              }
              @if (method.status === 'ACTIVE' || method.status === 'PENDING' || method.status === 'PENDING_3DS') {
                <button
                  class="btn btn-danger-outline btn-sm"
                  type="button"
                  [disabled]="busyId() !== null"
                  (click)="revoke(method)"
                >
                  Отозвать
                </button>
              }
            </div>
          </article>
        }
      </div>
    }
  `,
})
export class WalletPage implements OnInit {
  private readonly walletService = inject(WalletService);
  private readonly session = inject(SessionService);
  private readonly pspHosted = inject(PspHostedService);

  protected readonly methods = signal<PaymentMethod[]>([]);
  protected readonly loading = signal(true);
  protected readonly binding = signal(false);
  protected readonly busyId = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly success = signal<string | null>(null);
  protected readonly pendingBind = signal<{
    providerPaymentMethodId: string;
    idempotencyKey: string;
  } | null>(null);

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.walletService.list().subscribe({
      next: (methods) => {
        this.methods.set(methods);
        this.loading.set(false);
      },
      error: (exception: unknown) => {
        this.error.set(errorMessage(exception));
        this.loading.set(false);
      },
    });
  }

  protected resetPendingBind(): void {
    if (this.binding()) {
      return;
    }
    this.pendingBind.set(null);
    this.error.set(null);
    this.success.set(null);
  }

  protected statusLabel(status: string): string {
    switch (status) {
      case 'ACTIVE':
        return 'Активна';
      case 'REVOKED':
        return 'Отозвана';
      case 'PENDING':
      case 'PENDING_3DS':
        return 'Ожидает подтверждения';
      default:
        return status;
    }
  }

  protected async bindNewCard(): Promise<void> {
    const customer = this.session.customer();
    if (!customer || this.binding()) {
      return;
    }
    this.binding.set(true);
    this.error.set(null);
    this.success.set(null);
    try {
      let pending = this.pendingBind();
      if (!pending) {
        const providerPaymentMethodId = await this.pspHosted.bindCard(customer.customerId);
        pending = { providerPaymentMethodId, idempotencyKey: newIdempotencyKey('bind') };
        this.pendingBind.set(pending);
      }
      const method = await firstValueFrom(
        this.walletService.bind(pending.providerPaymentMethodId, pending.idempotencyKey),
      );
      this.pendingBind.set(null);
      this.success.set(`Карта ${this.brand(method.brand)} •••• ${method.last4} привязана.`);
      this.load();
    } catch (exception: unknown) {
      this.error.set(errorMessage(exception));
    } finally {
      this.binding.set(false);
    }
  }

  protected makeDefault(method: PaymentMethod): void {
    if (this.busyId()) {
      return;
    }
    this.busyId.set(method.id);
    this.error.set(null);
    this.success.set(null);
    this.walletService.setDefault(method.id).subscribe({
      next: () => {
        this.busyId.set(null);
        this.success.set('Основная карта обновлена.');
        this.load();
      },
      error: (exception: unknown) => {
        this.busyId.set(null);
        this.error.set(errorMessage(exception));
      },
    });
  }

  protected revoke(method: PaymentMethod): void {
    if (this.busyId()) {
      return;
    }
    if (!window.confirm(`Отозвать карту ${this.brand(method.brand)} •••• ${method.last4}?`)) {
      return;
    }
    this.busyId.set(method.id);
    this.error.set(null);
    this.success.set(null);
    this.walletService.revoke(method.id).subscribe({
      next: () => {
        this.busyId.set(null);
        this.success.set('Карта отозвана.');
        this.load();
      },
      error: (exception: unknown) => {
        this.busyId.set(null);
        this.error.set(errorMessage(exception));
      },
    });
  }

  protected brand(value: string): string {
    return formatCardBrand(value);
  }

  protected expiry(month: number, year: number): string {
    return formatExpiry(month, year);
  }

  protected date(value: string): string {
    return formatDateTime(value);
  }
}
