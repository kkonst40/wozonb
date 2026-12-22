import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { catchError, of } from 'rxjs';

import { errorMessage, formatCardBrand, formatDateTime, formatMoney } from '../../core/api.utils';
import { AdminService } from '../../core/admin.service';
import {
  AdminPayment,
  Customer,
  ManualReconciliationQueueItem,
  ManualReconciliationResult,
} from '../../core/models/api.models';
import { paymentStatusClass, paymentStatusLabel } from '../../core/status.utils';

@Component({
  selector: 'app-admin-payments-page',
  imports: [ReactiveFormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Платежи и ручная сверка</h1>
        <p>Платежи покупателей и очередь ручной сверки.</p>
      </div>
      <button class="btn btn-secondary btn-sm" type="button" (click)="refresh()">Обновить</button>
    </div>

    @if (result(); as outcome) {
      <div class="alert alert-success stack" style="margin-bottom: 16px">
        <div class="row" style="justify-content: space-between">
          <strong>Сверка выполнена: {{ outcomeLabel(outcome.outcome) }}</strong>
          <button class="btn btn-secondary btn-sm" type="button" (click)="dismissResult()">Скрыть</button>
        </div>
        <div class="small">
          Платёж {{ outcome.paymentId.slice(0, 8) }} · статус: {{ paymentStatusLabel(outcome.status) }} ·
          {{ money(outcome.amount, outcome.currency) }} · ручных повторов: {{ outcome.manualRetryCount }}
        </div>
        @if (outcome.message) {
          <div class="small">{{ outcome.message }}</div>
        }
      </div>
    }

    <div class="stack">
      <section class="card stack">
        <div class="card-title-row">
          <div class="row">
            <h2 style="margin: 0">Очередь ручной сверки</h2>
            <span class="badge badge-accent">В очереди: {{ queue().length }}</span>
          </div>
          <button class="btn btn-secondary btn-sm" type="button" [disabled]="queueLoading()" (click)="loadQueue()">
            {{ queueLoading() ? 'Обновляем…' : 'Обновить очередь' }}
          </button>
        </div>

        @if (queueError()) {
          <div class="alert alert-error">{{ queueError() }}</div>
        } @else if (queueLoading() && queue().length === 0) {
          <div class="skeleton">Загружаем очередь…</div>
        } @else if (queue().length === 0) {
          <div class="empty-state">Очередь ручной сверки пуста.</div>
        } @else {
          <div class="list">
            @for (item of queue(); track item.paymentId) {
              <article class="card-flat stack">
                <div class="row" style="justify-content: space-between">
                  <div class="row">
                    <strong>Платёж {{ item.paymentId.slice(0, 8) }}</strong>
                    <span [class]="paymentStatusClass(item.status)">{{ paymentStatusLabel(item.status) }}</span>
                  </div>
                  <span class="price">{{ money(item.amount, item.currency) }}</span>
                </div>
                <div class="muted small">
                  <a [routerLink]="['/admin/orders', item.orderId]">Заказ {{ item.orderId.slice(0, 8) }}</a>
                  · создан {{ date(item.createdAt) }}
                  · попыток списания: {{ item.attemptCount }}
                  · попыток сверки: {{ item.reconciliationAttemptCount }}
                  · ручных повторов: {{ item.manualRetryCount }}
                  · ожидает с {{ date(item.manualReconciliationSince) }}
                </div>
                @if (item.lastError) {
                  <div class="alert alert-error">Последняя ошибка: {{ item.lastError }}</div>
                }
                <div class="row">
                  <button
                    class="btn btn-secondary btn-sm"
                    type="button"
                    (click)="toggleReconcile(item.paymentId)"
                  >
                    {{ activeFormPaymentId() === item.paymentId ? 'Скрыть форму' : 'Провести сверку' }}
                  </button>
                </div>

                @if (activeFormPaymentId() === item.paymentId) {
                  <form class="card stack" [formGroup]="reconcileForm" (ngSubmit)="submitReconcile(item)">
                    @if (actionError()) {
                      <div class="alert alert-error">{{ actionError() }}</div>
                    }
                    <div class="form-grid">
                      <div class="form-field">
                        <label for="admin-reconcile-mode">Действие</label>
                        <select id="admin-reconcile-mode" class="select" formControlName="mode">
                          <option value="RECONCILE">Сверить и завершить</option>
                          <option value="LOOKUP_ONLY">Только проверить статус</option>
                          <option value="LOOKUP_AND_RETRY">Проверить и повторить списание</option>
                        </select>
                      </div>
                      <div class="form-field">
                        <label for="admin-reconcile-operator">Оператор</label>
                        <input
                          id="admin-reconcile-operator"
                          class="input"
                          type="text"
                          maxlength="200"
                          formControlName="operator"
                          placeholder="Имя или логин оператора"
                          autocomplete="off"
                        />
                        @if (
                          reconcileForm.controls.operator.touched && reconcileForm.controls.operator.invalid
                        ) {
                          <span class="form-error">Укажите оператора</span>
                        }
                      </div>
                    </div>
                    <div class="form-field" style="margin-bottom: 0">
                      <label for="admin-reconcile-note">Комментарий</label>
                      <input
                        id="admin-reconcile-note"
                        class="input"
                        type="text"
                        maxlength="500"
                        formControlName="note"
                        placeholder="Необязательно"
                        autocomplete="off"
                      />
                      @if (reconcileForm.controls.note.touched && reconcileForm.controls.note.invalid) {
                        <span class="form-error">Комментарий не должен превышать 500 символов</span>
                      }
                    </div>
                    <div class="row">
                      <button class="btn" type="submit" [disabled]="busyPaymentId() === item.paymentId">
                        {{ busyPaymentId() === item.paymentId ? 'Выполняем…' : 'Выполнить сверку' }}
                      </button>
                      <button
                        class="btn btn-secondary"
                        type="button"
                        [disabled]="busyPaymentId() === item.paymentId"
                        (click)="closeReconcile()"
                      >
                        Отмена
                      </button>
                    </div>
                  </form>
                }
              </article>
            }
          </div>
        }
      </section>

      <section class="card stack">
        <div class="card-title-row">
          <h2 style="margin: 0">Все платежи</h2>
        </div>

        <div class="filters" style="margin-bottom: 0">
          <div class="form-field">
            <label for="admin-payments-customer">Клиент</label>
            <select
              id="admin-payments-customer"
              class="select"
              [value]="customerId()"
              (change)="onCustomerChange($event)"
            >
              <option value="">Все клиенты</option>
              @for (customer of customers(); track customer.customerId) {
                <option [value]="customer.customerId">{{ customerOption(customer) }}</option>
              }
            </select>
          </div>
          <div class="form-field">
            <label for="admin-payments-status">Статус</label>
            <select id="admin-payments-status" class="select" [value]="status()" (change)="onStatusChange($event)">
              <option value="">Все статусы</option>
              <option value="PENDING">Ожидает обработки</option>
              <option value="PROCESSING">Обрабатывается</option>
              <option value="RECONCILIATION_REQUIRED">Требует сверки</option>
              <option value="RECONCILING">Сверяется</option>
              <option value="MANUAL_RECONCILIATION_REQUIRED">Требует ручной сверки</option>
              <option value="SUCCEEDED">Оплачен</option>
              <option value="DECLINED">Отклонён</option>
              <option value="FAILED">Ошибка оплаты</option>
            </select>
          </div>
        </div>

        @if (paymentsLoading()) {
          <div class="skeleton">Загружаем платежи…</div>
        } @else if (paymentsError()) {
          <div class="alert alert-error">{{ paymentsError() }}</div>
        } @else if (payments().length === 0) {
          <div class="empty-state">Платежей не найдено.</div>
        } @else {
          <div class="list">
            @for (payment of payments(); track payment.paymentId) {
              <article class="card-flat stack">
                <div class="row" style="justify-content: space-between">
                  <div class="row">
                    <strong>Платёж {{ payment.paymentId.slice(0, 8) }}</strong>
                    <span [class]="paymentStatusClass(payment.status)">{{ paymentStatusLabel(payment.status) }}</span>
                  </div>
                  <span class="price">{{ money(payment.amount, payment.currency) }}</span>
                </div>
                <div class="muted small">
                  <a [routerLink]="['/admin/orders', payment.orderId]">Заказ {{ payment.orderId.slice(0, 8) }}</a>
                  · клиент: {{ customerLabel(payment.customerId) }}
                  · карта: {{ cardLabel(payment.cardBrand, payment.cardLast4) }}
                  · создан {{ date(payment.createdAt) }}
                  · завершён {{ date(payment.completedAt) }}
                </div>
                @if (payment.status === 'MANUAL_RECONCILIATION_REQUIRED') {
                  <div class="muted small">Ожидает ручной сверки с {{ date(payment.manualReconciliationSince) }}</div>
                }
                <details>
                  <summary class="muted small">Дополнительные сведения</summary>
                  <dl class="kv" style="margin-top: 8px">
                    <dt>Попыток списания</dt>
                    <dd>{{ payment.attemptCount }}</dd>
                    <dt>Попыток сверки</dt>
                    <dd>{{ payment.reconciliationAttemptCount }}</dd>
                    <dt>Ручных повторов</dt>
                    <dd>{{ payment.manualRetryCount }}</dd>
                    <dt>Код отказа</dt>
                    <dd>{{ payment.declineCode || '—' }}</dd>
                    <dt>Последняя ошибка</dt>
                    <dd>{{ payment.lastError || '—' }}</dd>
                    <dt>Ссылка в платёжной системе</dt>
                    <dd class="mono">{{ payment.gatewayReference || '—' }}</dd>
                  </dl>
                </details>
              </article>
            }
          </div>

          <div class="pagination">
            <button class="btn btn-secondary btn-sm" type="button" [disabled]="page() <= 0" (click)="loadPayments(page() - 1)">
              Назад
            </button>
            <span class="muted small">Страница {{ page() + 1 }} из {{ totalPages() || 1 }} · всего {{ totalElements() }}</span>
            <button
              class="btn btn-secondary btn-sm"
              type="button"
              [disabled]="page() + 1 >= totalPages()"
              (click)="loadPayments(page() + 1)"
            >
              Вперёд
            </button>
          </div>
        }
      </section>
    </div>
  `,
})
export class AdminPaymentsPage implements OnInit {
  private readonly admin = inject(AdminService);

  protected readonly queue = signal<ManualReconciliationQueueItem[]>([]);
  protected readonly queueLoading = signal(true);
  protected readonly queueError = signal<string | null>(null);
  protected readonly payments = signal<AdminPayment[]>([]);
  protected readonly paymentsLoading = signal(true);
  protected readonly paymentsError = signal<string | null>(null);
  protected readonly customers = signal<Customer[]>([]);
  protected readonly page = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly totalElements = signal(0);
  protected readonly customerId = signal('');
  protected readonly status = signal('');

  protected readonly activeFormPaymentId = signal<string | null>(null);
  protected readonly busyPaymentId = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly result = signal<ManualReconciliationResult | null>(null);

  protected readonly reconcileForm = new FormGroup({
    mode: new FormControl('RECONCILE', { nonNullable: true }),
    operator: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(200)],
    }),
    note: new FormControl('', {
      nonNullable: true,
      validators: [Validators.maxLength(500)],
    }),
  });

  ngOnInit(): void {
    this.admin
      .listAllCustomers()
      .pipe(catchError(() => of([])))
      .subscribe((customers) => this.customers.set(customers));
    this.loadQueue();
    this.loadPayments(0);
  }

  protected loadQueue(): void {
    this.queueLoading.set(true);
    this.queueError.set(null);
    this.admin.manualQueue(100).subscribe({
      next: (items) => {
        this.queue.set(items);
        this.queueLoading.set(false);
      },
      error: (exception: unknown) => {
        this.queue.set([]);
        this.queueError.set(errorMessage(exception));
        this.queueLoading.set(false);
      },
    });
  }

  protected loadPayments(page: number): void {
    this.paymentsLoading.set(true);
    this.paymentsError.set(null);
    this.admin
      .listPayments({
        page,
        size: 10,
        customerId: this.customerId() || null,
        status: this.status() || null,
      })
      .subscribe({
        next: (result) => {
          this.payments.set(result.items);
          this.page.set(result.page);
          this.totalPages.set(result.totalPages);
          this.totalElements.set(result.totalElements);
          this.paymentsLoading.set(false);
        },
        error: (exception: unknown) => {
          this.paymentsError.set(errorMessage(exception));
          this.paymentsLoading.set(false);
        },
      });
  }

  protected refresh(): void {
    this.loadQueue();
    this.loadPayments(this.page());
  }

  protected onCustomerChange(event: Event): void {
    this.customerId.set((event.target as HTMLSelectElement).value);
    this.loadPayments(0);
  }

  protected onStatusChange(event: Event): void {
    this.status.set((event.target as HTMLSelectElement).value);
    this.loadPayments(0);
  }

  protected toggleReconcile(paymentId: string): void {
    if (this.activeFormPaymentId() === paymentId) {
      this.closeReconcile();
      return;
    }
    this.activeFormPaymentId.set(paymentId);
    this.actionError.set(null);
    this.reconcileForm.reset({ mode: 'RECONCILE', operator: '', note: '' });
  }

  protected closeReconcile(): void {
    this.activeFormPaymentId.set(null);
    this.actionError.set(null);
  }

  protected submitReconcile(item: ManualReconciliationQueueItem): void {
    if (this.busyPaymentId()) {
      return;
    }
    this.actionError.set(null);
    if (this.reconcileForm.invalid || !this.reconcileForm.controls.operator.value.trim()) {
      this.reconcileForm.markAllAsTouched();
      if (!this.reconcileForm.controls.operator.value.trim()) {
        this.actionError.set('Укажите оператора.');
      }
      return;
    }
    const raw = this.reconcileForm.getRawValue();
    const note = raw.note.trim();
    this.busyPaymentId.set(item.paymentId);
    this.admin
      .reconcile(item.paymentId, {
        mode: raw.mode,
        operator: raw.operator.trim(),
        note: note === '' ? null : note,
      })
      .subscribe({
        next: (result) => {
          this.busyPaymentId.set(null);
          this.activeFormPaymentId.set(null);
          this.reconcileForm.reset({ mode: 'RECONCILE', operator: '', note: '' });
          this.result.set(result);
          this.loadQueue();
          this.loadPayments(this.page());
        },
        error: (exception: unknown) => {
          this.busyPaymentId.set(null);
          this.actionError.set(errorMessage(exception));
        },
      });
  }

  protected dismissResult(): void {
    this.result.set(null);
  }

  protected paymentStatusLabel(status: string): string {
    return paymentStatusLabel(status);
  }

  protected paymentStatusClass(status: string): string {
    return paymentStatusClass(status);
  }

  protected outcomeLabel(outcome: string): string {
    switch (outcome) {
      case 'LOOKUP_FOUND':
        return 'платёж найден в платёжной системе';
      case 'LOOKUP_NOT_FOUND':
        return 'платёж не найден в платёжной системе';
      case 'LOOKUP_UNKNOWN':
        return 'статус платежа не определён';
      case 'LOOKUP_ERROR':
        return 'не удалось проверить платёж';
      case 'COMPLETED_SUCCEEDED':
        return 'платёж подтверждён';
      case 'COMPLETED_DECLINED':
        return 'платёж отклонён';
      case 'COMPLETED_FAILED':
        return 'платёж завершился ошибкой';
      case 'CHARGE_SUCCEEDED':
        return 'повторное списание прошло успешно';
      case 'CHARGE_DECLINED':
        return 'повторное списание отклонено';
      case 'CHARGE_FAILED':
        return 'повторное списание завершилось ошибкой';
      case 'STILL_MANUAL':
        return 'платёж остаётся в ручной сверке';
      default:
        return 'сверка завершена';
    }
  }

  protected customerOption(customer: Customer): string {
    return customer.name ? `${customer.name} (${customer.email})` : customer.email;
  }

  protected customerLabel(customerId: string): string {
    const customer = this.customers().find((item) => item.customerId === customerId);
    return customer ? this.customerOption(customer) : '—';
  }

  protected cardLabel(brand: string | null, last4: string | null): string {
    if (!brand && !last4) {
      return '—';
    }
    return `${formatCardBrand(brand)}${last4 ? ' •••• ' + last4 : ''}`;
  }

  protected money(amount: number, currency: string): string {
    return formatMoney(amount, currency);
  }

  protected date(value: string | null): string {
    return formatDateTime(value);
  }
}
