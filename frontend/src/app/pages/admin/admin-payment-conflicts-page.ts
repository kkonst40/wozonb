import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { errorMessage, formatDateTime, formatMoney } from '../../core/api.utils';
import { AdminService } from '../../core/admin.service';
import { PaymentConflict, PaymentConflictResolution } from '../../core/models/api.models';
import {
  orderStatusClass,
  orderStatusLabel,
  paymentConflictReasonClass,
  paymentConflictReasonLabel,
  paymentConflictResolutionClass,
  paymentConflictResolutionLabel,
  paymentResultEventLabel,
  paymentStatusClass,
  paymentStatusLabel,
} from '../../core/status.utils';

@Component({
  selector: 'app-admin-payment-conflicts-page',
  imports: [ReactiveFormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Конфликты платежей</h1>
        <p>Расхождения по результатам оплат и их ручное закрытие оператором.</p>
      </div>
      <button class="btn btn-secondary btn-sm" type="button" (click)="refresh()">Обновить</button>
    </div>

    @if (result(); as outcome) {
      <div class="alert alert-success stack" style="margin-bottom: 16px">
        <div class="row" style="justify-content: space-between">
          <strong>Конфликт закрыт: {{ resolutionLabel(outcome.resolution) }}</strong>
          <button class="btn btn-secondary btn-sm" type="button" (click)="dismissResult()">Скрыть</button>
        </div>
        <div class="small">
          Заказ {{ outcome.orderId.slice(0, 8) }} · оператор: {{ outcome.resolvedBy || '—' }} ·
          {{ date(outcome.resolvedAt) }}
        </div>
        <div class="small">Статус заказа и платёж не изменились.</div>
      </div>
    }

    <div class="filters">
      <div class="form-field">
        <label for="admin-conflicts-state">Состояние</label>
        <select
          id="admin-conflicts-state"
          class="select"
          [value]="resolved() ? 'true' : 'false'"
          (change)="onStateChange($event)"
        >
          <option value="false">Открытые</option>
          <option value="true">Закрытые</option>
        </select>
      </div>
      <div class="form-field">
        <label for="admin-conflicts-reason">Причина</label>
        <select
          id="admin-conflicts-reason"
          class="select"
          [value]="reason()"
          (change)="onReasonChange($event)"
        >
          <option value="">Все причины</option>
          <option value="SUCCEEDED_AFTER_CANCELLED">Оплата после отмены</option>
          <option value="FAILED_AFTER_CONFIRMED">Сбой оплаты после подтверждения</option>
          <option value="OTHER_TERMINAL_CONFLICT">Другое расхождение</option>
        </select>
      </div>
    </div>

    @if (loading()) {
      <div class="skeleton">Загружаем конфликты…</div>
    } @else if (error()) {
      <div class="alert alert-error">{{ error() }}</div>
    } @else if (conflicts().length === 0) {
      <div class="empty-state">
        {{ resolved() ? 'Закрытых конфликтов не найдено.' : 'Открытых конфликтов нет.' }}
      </div>
    } @else {
      <div class="list">
        @for (item of conflicts(); track item.id) {
          <article class="card-flat stack">
            <div class="row" style="justify-content: space-between">
              <div class="row">
                <strong>Конфликт {{ item.id.slice(0, 8) }}</strong>
                <span [class]="reasonClass(item.reason)">{{ reasonLabel(item.reason) }}</span>
                @if (item.resolvedAt) {
                  <span [class]="resolutionClass(item.resolution)">{{
                    resolutionLabel(item.resolution)
                  }}</span>
                }
              </div>
              <span class="price">{{ money(item.amount, item.currency) }}</span>
            </div>

            <div class="muted small">
              <a [routerLink]="['/admin/orders', item.orderId]">Заказ {{ item.orderId.slice(0, 8) }}</a>
              ·
              <a [routerLink]="['/admin/orders', item.orderId]" fragment="payment">
                Платёж {{ item.paymentId.slice(0, 8) }}
              </a>
              · обнаружен {{ date(item.detectedAt) }}
            </div>

            <div class="row">
              <span class="muted small">Статус заказа:</span>
              <span [class]="orderStatusClass(item.currentOrderStatus)">{{
                orderStatusLabel(item.currentOrderStatus)
              }}</span>
              <span class="muted small">Результат оплаты:</span>
              <span [class]="paymentStatusClass(item.incomingStatus)">{{
                paymentStatusLabel(item.incomingStatus)
              }}</span>
            </div>
            <div class="muted small">Событие: {{ eventLabel(item.eventType) }}</div>

            @if (item.resolvedAt) {
              <dl class="kv">
                <dt>Закрыт</dt>
                <dd>{{ date(item.resolvedAt) }}</dd>
                <dt>Решение</dt>
                <dd>{{ resolutionLabel(item.resolution) }}</dd>
                <dt>Оператор</dt>
                <dd>{{ item.resolvedBy || '—' }}</dd>
                <dt>Комментарий</dt>
                <dd>{{ item.notes || '—' }}</dd>
              </dl>
            } @else {
              <div class="row">
                <button
                  class="btn btn-secondary btn-sm"
                  type="button"
                  (click)="toggleResolve(item.id)"
                >
                  {{ activeFormId() === item.id ? 'Скрыть форму' : 'Закрыть конфликт' }}
                </button>
              </div>

              @if (activeFormId() === item.id) {
                <form class="card stack" [formGroup]="resolveForm" (ngSubmit)="submitResolve(item)">
                  @if (actionError()) {
                    <div class="alert alert-error">{{ actionError() }}</div>
                  }
                  <div class="alert alert-info">
                    Закрытие фиксирует решение оператора. Статус заказа и платёж при этом не изменяются.
                    @if (item.reason === 'SUCCEEDED_AFTER_CANCELLED') {
                      Если возврат средств уже выполнен, выберите «Возврат подтверждён».
                    }
                  </div>
                  <div class="form-grid">
                    <div class="form-field">
                      <label [for]="'admin-conflict-resolution-' + item.id">Решение</label>
                      <select
                        [id]="'admin-conflict-resolution-' + item.id"
                        class="select"
                        formControlName="resolution"
                      >
                        <option value="ACKNOWLEDGED">Принято к сведению</option>
                        @if (item.reason === 'SUCCEEDED_AFTER_CANCELLED') {
                          <option value="REFUND_CONFIRMED">Возврат подтверждён</option>
                        }
                      </select>
                    </div>
                    <div class="form-field">
                      <label [for]="'admin-conflict-operator-' + item.id">Оператор</label>
                      <input
                        [id]="'admin-conflict-operator-' + item.id"
                        class="input"
                        type="text"
                        maxlength="255"
                        formControlName="operator"
                        placeholder="Имя или логин оператора"
                        autocomplete="off"
                      />
                      @if (
                        resolveForm.controls.operator.touched && resolveForm.controls.operator.invalid
                      ) {
                        <span class="form-error">Укажите оператора</span>
                      }
                    </div>
                  </div>
                  <div class="form-field" style="margin-bottom: 0">
                    <label [for]="'admin-conflict-note-' + item.id">Комментарий</label>
                    <textarea
                      [id]="'admin-conflict-note-' + item.id"
                      class="input"
                      rows="3"
                      maxlength="1000"
                      formControlName="note"
                      placeholder="Опишите, что проверено и почему конфликт закрыт"
                    ></textarea>
                    @if (resolveForm.controls.note.touched && resolveForm.controls.note.invalid) {
                      <span class="form-error">Укажите комментарий (до 1000 символов)</span>
                    }
                  </div>
                  <div class="row">
                    <button class="btn" type="submit" [disabled]="busyConflictId() === item.id">
                      {{ busyConflictId() === item.id ? 'Закрываем…' : 'Закрыть конфликт' }}
                    </button>
                    <button
                      class="btn btn-secondary"
                      type="button"
                      [disabled]="busyConflictId() === item.id"
                      (click)="closeResolve()"
                    >
                      Отмена
                    </button>
                  </div>
                </form>
              }
            }
          </article>
        }
      </div>

      <div class="pagination">
        <button
          class="btn btn-secondary btn-sm"
          type="button"
          [disabled]="page() <= 0"
          (click)="load(page() - 1)"
        >
          Назад
        </button>
        <span class="muted small"
          >Страница {{ page() + 1 }} из {{ totalPages() || 1 }} · всего {{ totalElements() }}</span
        >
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
export class AdminPaymentConflictsPage implements OnInit {
  private readonly admin = inject(AdminService);

  protected readonly conflicts = signal<PaymentConflict[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly page = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly totalElements = signal(0);
  protected readonly resolved = signal(false);
  protected readonly reason = signal('');

  protected readonly activeFormId = signal<string | null>(null);
  protected readonly busyConflictId = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly result = signal<PaymentConflict | null>(null);

  protected readonly resolveForm = new FormGroup({
    resolution: new FormControl<PaymentConflictResolution>('ACKNOWLEDGED', { nonNullable: true }),
    operator: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(255)],
    }),
    note: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(1000)],
    }),
  });

  ngOnInit(): void {
    this.load(0);
  }

  protected load(page: number): void {
    this.loading.set(true);
    this.error.set(null);
    this.admin
      .listPaymentConflicts({
        resolved: this.resolved(),
        reason: this.reason() || null,
        page,
        size: 10,
      })
      .subscribe({
        next: (result) => {
          this.conflicts.set(result.items);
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

  protected refresh(): void {
    this.load(this.page());
  }

  protected onStateChange(event: Event): void {
    this.resolved.set((event.target as HTMLSelectElement).value === 'true');
    this.closeResolve();
    this.load(0);
  }

  protected onReasonChange(event: Event): void {
    this.reason.set((event.target as HTMLSelectElement).value);
    this.closeResolve();
    this.load(0);
  }

  protected toggleResolve(conflictId: string): void {
    if (this.activeFormId() === conflictId) {
      this.closeResolve();
      return;
    }
    this.activeFormId.set(conflictId);
    this.actionError.set(null);
    this.resolveForm.reset({ resolution: 'ACKNOWLEDGED', operator: '', note: '' });
  }

  protected closeResolve(): void {
    this.activeFormId.set(null);
    this.actionError.set(null);
  }

  protected submitResolve(item: PaymentConflict): void {
    if (this.busyConflictId()) {
      return;
    }
    this.actionError.set(null);
    const raw = this.resolveForm.getRawValue();
    const operator = raw.operator.trim();
    const note = raw.note.trim();
    if (this.resolveForm.invalid || !operator || !note) {
      this.resolveForm.markAllAsTouched();
      if (!operator) {
        this.actionError.set('Укажите оператора.');
      } else if (!note) {
        this.actionError.set('Укажите комментарий.');
      }
      return;
    }
    this.busyConflictId.set(item.id);
    this.admin
      .resolvePaymentConflict(item.id, {
        resolution: raw.resolution,
        operator,
        note,
      })
      .subscribe({
        next: (result) => {
          this.busyConflictId.set(null);
          this.activeFormId.set(null);
          this.actionError.set(null);
          this.resolveForm.reset({ resolution: 'ACKNOWLEDGED', operator: '', note: '' });
          this.result.set(result);
          const nextPage =
            this.conflicts().length === 1 && this.page() > 0 ? this.page() - 1 : this.page();
          this.load(nextPage);
        },
        error: (exception: unknown) => {
          this.busyConflictId.set(null);
          this.actionError.set(errorMessage(exception));
        },
      });
  }

  protected dismissResult(): void {
    this.result.set(null);
  }

  protected reasonLabel(reason: string): string {
    return paymentConflictReasonLabel(reason);
  }

  protected reasonClass(reason: string): string {
    return paymentConflictReasonClass(reason);
  }

  protected resolutionLabel(resolution: string | null): string {
    return paymentConflictResolutionLabel(resolution);
  }

  protected resolutionClass(resolution: string | null): string {
    return paymentConflictResolutionClass(resolution);
  }

  protected eventLabel(eventType: string): string {
    return paymentResultEventLabel(eventType);
  }

  protected orderStatusLabel(status: string): string {
    return orderStatusLabel(status);
  }

  protected orderStatusClass(status: string): string {
    return orderStatusClass(status);
  }

  protected paymentStatusLabel(status: string): string {
    return paymentStatusLabel(status);
  }

  protected paymentStatusClass(status: string): string {
    return paymentStatusClass(status);
  }

  protected money(amount: number, currency: string): string {
    return formatMoney(amount, currency);
  }

  protected date(value: string | null): string {
    return formatDateTime(value);
  }
}
