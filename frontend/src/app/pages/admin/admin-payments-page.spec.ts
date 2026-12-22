import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import {
  AdminPayment,
  Customer,
  ManualReconciliationQueueItem,
  ManualReconciliationResult,
  Page,
} from '../../core/models/api.models';
import { AdminPaymentsPage } from './admin-payments-page';

const PAYMENT_ID = '11111111-1111-1111-1111-111111111111';
const ORDER_ID = '22222222-2222-2222-2222-222222222222';
const CUSTOMER_ID = '33333333-3333-3333-3333-333333333333';

function queueItem(overrides: Partial<ManualReconciliationQueueItem> = {}): ManualReconciliationQueueItem {
  return {
    paymentId: PAYMENT_ID,
    orderId: ORDER_ID,
    status: 'MANUAL_RECONCILIATION_REQUIRED',
    attemptCount: 2,
    reconciliationAttemptCount: 1,
    manualRetryCount: 0,
    manualReconciliationSince: '2026-01-01T01:00:00Z',
    amount: 42.5,
    currency: 'USD',
    lastError: 'Gateway timeout',
    createdAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

function payment(overrides: Partial<AdminPayment> = {}): AdminPayment {
  return {
    paymentId: PAYMENT_ID,
    orderId: ORDER_ID,
    customerId: CUSTOMER_ID,
    status: 'MANUAL_RECONCILIATION_REQUIRED',
    amount: 42.5,
    currency: 'USD',
    paymentMethodId: null,
    cardBrand: 'visa',
    cardLast4: '4242',
    declineCode: null,
    lastError: 'Gateway timeout',
    gatewayReference: 'ch_123',
    attemptCount: 2,
    reconciliationAttemptCount: 1,
    manualRetryCount: 0,
    manualReconciliationSince: '2026-01-01T01:00:00Z',
    createdAt: '2026-01-01T00:00:00Z',
    completedAt: null,
    ...overrides,
  };
}

function reconcileResult(overrides: Partial<ManualReconciliationResult> = {}): ManualReconciliationResult {
  return {
    paymentId: PAYMENT_ID,
    orderId: ORDER_ID,
    status: 'SUCCEEDED',
    outcome: 'COMPLETED_SUCCEEDED',
    manualRetryCount: 1,
    manualReconciliationSince: null,
    amount: 42.5,
    currency: 'USD',
    message: 'Charge found in payment gateway',
    createdAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

function page<T>(items: T[]): Page<T> {
  return { items, page: 0, size: 10, totalElements: items.length, totalPages: 1 };
}

describe('AdminPaymentsPage', () => {
  let fixture: ComponentFixture<AdminPaymentsPage>;
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [AdminPaymentsPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AdminPaymentsPage);
  });

  afterEach(() => {
    httpMock.verify();
  });

  function loadInitial(queue: ManualReconciliationQueueItem[] = [queueItem()]): void {
    const customer: Customer = {
      customerId: CUSTOMER_ID,
      email: 'anna@example.com',
      name: 'Анна',
      createdAt: '2026-01-01T00:00:00Z',
      updatedAt: '2026-01-01T00:00:00Z',
    };
    fixture.detectChanges();
    httpMock
      .expectOne('/api/admin/customers?page=0&size=100')
      .flush(page([customer]));
    httpMock.expectOne('/api/admin/payments/manual-reconciliation?limit=100').flush(queue);
    httpMock.expectOne('/api/admin/payments?page=0&size=10').flush(page([payment()]));
    fixture.detectChanges();
  }

  function setInput(id: string, value: string): void {
    const element = fixture.nativeElement.querySelector(`#${id}`) as HTMLInputElement;
    element.value = value;
    element.dispatchEvent(new Event('input'));
  }

  function clickButton(label: string): void {
    const button = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find((item) =>
      item.textContent?.includes(label),
    );
    expect(button).toBeTruthy();
    button!.click();
    fixture.detectChanges();
  }

  it('shows the manual reconciliation queue and submits a reconciliation', () => {
    loadInitial();
    let text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Платёж 11111111');
    expect(text).toContain('Требует ручной сверки');

    clickButton('Провести сверку');
    setInput('admin-reconcile-operator', 'Оператор Иван');
    setInput('admin-reconcile-note', 'Проверено вручную');
    fixture.detectChanges();
    clickButton('Выполнить сверку');

    const request = httpMock.expectOne(
      `/api/admin/payments/${PAYMENT_ID}/manual-reconciliation`,
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      mode: 'RECONCILE',
      operator: 'Оператор Иван',
      note: 'Проверено вручную',
    });
    request.flush(reconcileResult());
    httpMock.expectOne('/api/admin/payments/manual-reconciliation?limit=100').flush([]);
    httpMock.expectOne('/api/admin/payments?page=0&size=10').flush(page([payment({ status: 'SUCCEEDED' })]));
    fixture.detectChanges();

    text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Сверка выполнена: платёж подтверждён');
    expect(text).toContain('Очередь ручной сверки пуста.');
  });

  it('requires an operator before calling the API', () => {
    loadInitial();
    clickButton('Провести сверку');
    clickButton('Выполнить сверку');

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Укажите оператора.');
    httpMock.expectNone(`/api/admin/payments/${PAYMENT_ID}/manual-reconciliation`);
  });

  it('filters payments by status and customer', () => {
    loadInitial();
    const statusSelect = fixture.nativeElement.querySelector('#admin-payments-status') as HTMLSelectElement;
    statusSelect.value = 'FAILED';
    statusSelect.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    httpMock.expectOne('/api/admin/payments?page=0&size=10&status=FAILED').flush(page([]));
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent ?? '').toContain('Платежей не найдено.');
  });
});
