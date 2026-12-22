import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { Page, PaymentConflict } from '../../core/models/api.models';
import { AdminPaymentConflictsPage } from './admin-payment-conflicts-page';

const CONFLICT_ID = '99999999-9999-9999-9999-999999999999';
const EVENT_ID = '55555555-5555-5555-5555-555555555555';
const ORDER_ID = '22222222-2222-2222-2222-222222222222';
const PAYMENT_ID = '66666666-6666-6666-6666-666666666666';

function conflict(overrides: Partial<PaymentConflict> = {}): PaymentConflict {
  return {
    id: CONFLICT_ID,
    eventId: EVENT_ID,
    orderId: ORDER_ID,
    paymentId: PAYMENT_ID,
    reason: 'SUCCEEDED_AFTER_CANCELLED',
    currentOrderStatus: 'CANCELLED',
    incomingStatus: 'SUCCEEDED',
    eventType: 'PaymentSucceeded',
    amount: 42.5,
    currency: 'USD',
    detectedAt: '2026-01-01T00:00:00Z',
    resolvedAt: null,
    resolution: null,
    resolvedBy: null,
    notes: null,
    ...overrides,
  };
}

function page<T>(items: T[], overrides: Partial<Page<T>> = {}): Page<T> {
  return { items, page: 0, size: 10, totalElements: items.length, totalPages: 1, ...overrides };
}

describe('AdminPaymentConflictsPage', () => {
  let fixture: ComponentFixture<AdminPaymentConflictsPage>;
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [AdminPaymentConflictsPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AdminPaymentConflictsPage);
  });

  afterEach(() => {
    httpMock.verify();
  });

  function loadInitial(items: PaymentConflict[] = [conflict()]): void {
    fixture.detectChanges();
    httpMock
      .expectOne('/api/admin/payment-conflicts?resolved=false&page=0&size=10')
      .flush(page(items));
    fixture.detectChanges();
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function clickButton(label: string): void {
    const button = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find((item) =>
      item.textContent?.includes(label),
    );
    expect(button).toBeTruthy();
    button!.click();
    fixture.detectChanges();
  }

  function setSelect(id: string, value: string): void {
    const element = fixture.nativeElement.querySelector(`#${id}`) as HTMLSelectElement;
    expect(element).toBeTruthy();
    element.value = value;
    element.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  function setInput(id: string, value: string): void {
    const element = fixture.nativeElement.querySelector(`#${id}`) as
      | HTMLInputElement
      | HTMLTextAreaElement;
    expect(element).toBeTruthy();
    element.value = value;
    element.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function submitResolution(): void {
    const button = fixture.nativeElement.querySelector(
      'form button[type="submit"]',
    ) as HTMLButtonElement;
    expect(button).toBeTruthy();
    button.click();
    fixture.detectChanges();
  }

  it('lists open conflicts and resolves one with REFUND_CONFIRMED', () => {
    loadInitial();

    let content = text();
    expect(content).toContain('Оплата после отмены');
    expect(content).toContain('Отменён');
    expect(content).toContain('Оплачен');
    expect(content).toContain('Заказ 22222222');
    expect(content).toContain('Платёж 66666666');

    const links = [...(fixture.nativeElement as HTMLElement).querySelectorAll('a')];
    expect(
      links.find((link) => link.textContent?.includes('Заказ 22222222'))?.getAttribute('href'),
    ).toBe(`/admin/orders/${ORDER_ID}`);
    expect(
      links.find((link) => link.textContent?.includes('Платёж 66666666'))?.getAttribute('href'),
    ).toBe(`/admin/orders/${ORDER_ID}#payment`);

    clickButton('Закрыть конфликт');
    const resolutionSelect = fixture.nativeElement.querySelector(
      `#admin-conflict-resolution-${CONFLICT_ID}`,
    ) as HTMLSelectElement;
    expect(resolutionSelect).toBeTruthy();
    expect([...resolutionSelect.options].map((option) => option.value)).toEqual([
      'ACKNOWLEDGED',
      'REFUND_CONFIRMED',
    ]);
    expect(text()).toContain('Если возврат средств уже выполнен');
    expect(text()).toContain('Статус заказа и платёж при этом не изменяются.');

    submitResolution();
    expect(text()).toContain('Укажите оператора.');
    httpMock.expectNone(`/api/admin/payment-conflicts/${CONFLICT_ID}/resolve`);

    setSelect(`admin-conflict-resolution-${CONFLICT_ID}`, 'REFUND_CONFIRMED');
    setInput(`admin-conflict-operator-${CONFLICT_ID}`, 'Оператор Анна');
    setInput(`admin-conflict-note-${CONFLICT_ID}`, 'Возврат выполнен вручную');
    submitResolution();

    const request = httpMock.expectOne(`/api/admin/payment-conflicts/${CONFLICT_ID}/resolve`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      resolution: 'REFUND_CONFIRMED',
      operator: 'Оператор Анна',
      note: 'Возврат выполнен вручную',
    });
    request.flush(
      conflict({
        resolvedAt: '2026-01-01T00:05:00Z',
        resolution: 'REFUND_CONFIRMED',
        resolvedBy: 'Оператор Анна',
        notes: 'Возврат выполнен вручную',
      }),
    );
    httpMock
      .expectOne('/api/admin/payment-conflicts?resolved=false&page=0&size=10')
      .flush(page([]));
    fixture.detectChanges();

    content = text();
    expect(content).toContain('Конфликт закрыт: Возврат подтверждён');
    expect(content).toContain('Статус заказа и платёж не изменились.');
    expect(content).toContain('Открытых конфликтов нет.');
  });

  it('hides REFUND_CONFIRMED for other reasons and shows a resolution error', () => {
    loadInitial([
      conflict({
        reason: 'FAILED_AFTER_CONFIRMED',
        currentOrderStatus: 'CONFIRMED',
        incomingStatus: 'FAILED',
        eventType: 'PaymentFailed',
      }),
    ]);

    expect(text()).toContain('Сбой оплаты после подтверждения');
    expect(text()).toContain('Подтверждён');
    expect(text()).toContain('Ошибка оплаты');

    clickButton('Закрыть конфликт');
    const resolutionSelect = fixture.nativeElement.querySelector(
      `#admin-conflict-resolution-${CONFLICT_ID}`,
    ) as HTMLSelectElement;
    expect([...resolutionSelect.options].map((option) => option.value)).toEqual(['ACKNOWLEDGED']);
    expect(text()).not.toContain('Возврат подтверждён');

    setInput(`admin-conflict-operator-${CONFLICT_ID}`, 'Оператор Иван');
    setInput(`admin-conflict-note-${CONFLICT_ID}`, 'Проверено вручную');
    submitResolution();

    const request = httpMock.expectOne(`/api/admin/payment-conflicts/${CONFLICT_ID}/resolve`);
    expect(request.request.body).toEqual({
      resolution: 'ACKNOWLEDGED',
      operator: 'Оператор Иван',
      note: 'Проверено вручную',
    });
    request.flush(
      {
        type: 'about:blank',
        title: 'Conflict',
        status: 409,
        detail: 'Конфликт уже закрыт другим оператором',
        code: 'payment_conflict_resolved',
      },
      { status: 409, statusText: 'Conflict' },
    );
    fixture.detectChanges();

    expect(text()).toContain('Конфликт уже закрыт другим оператором');
    const operator = fixture.nativeElement.querySelector(
      `#admin-conflict-operator-${CONFLICT_ID}`,
    ) as HTMLInputElement;
    expect(operator.value).toBe('Оператор Иван');
  });

  it('filters by state and reason and displays closed conflict details', () => {
    loadInitial();

    setSelect('admin-conflicts-state', 'true');
    httpMock
      .expectOne('/api/admin/payment-conflicts?resolved=true&page=0&size=10')
      .flush(
        page([
          conflict({
            resolvedAt: '2026-01-01T00:05:00Z',
            resolution: 'REFUND_CONFIRMED',
            resolvedBy: 'ops-admin',
            notes: 'Возврат выполнен',
          }),
        ]),
      );
    fixture.detectChanges();

    let content = text();
    expect(content).toContain('Возврат подтверждён');
    expect(content).toContain('ops-admin');
    expect(content).toContain('Возврат выполнен');
    expect(content).toContain('Закрыт');
    expect(content).not.toContain('Закрыть конфликт');

    setSelect('admin-conflicts-reason', 'FAILED_AFTER_CONFIRMED');
    httpMock
      .expectOne(
        '/api/admin/payment-conflicts?resolved=true&reason=FAILED_AFTER_CONFIRMED&page=0&size=10',
      )
      .flush(page([]));
    fixture.detectChanges();

    content = text();
    expect(content).toContain('Закрытых конфликтов не найдено.');
  });

  it('paginates through conflicts', () => {
    fixture.detectChanges();
    httpMock
      .expectOne('/api/admin/payment-conflicts?resolved=false&page=0&size=10')
      .flush(page([conflict()], { totalElements: 11, totalPages: 2 }));
    fixture.detectChanges();
    expect(text()).toContain('Страница 1 из 2 · всего 11');

    clickButton('Вперёд');
    httpMock
      .expectOne('/api/admin/payment-conflicts?resolved=false&page=1&size=10')
      .flush(page([conflict()], { page: 1, totalElements: 11, totalPages: 2 }));
    fixture.detectChanges();
    expect(text()).toContain('Страница 2 из 2 · всего 11');

    clickButton('Назад');
    httpMock
      .expectOne('/api/admin/payment-conflicts?resolved=false&page=0&size=10')
      .flush(page([conflict()], { totalElements: 11, totalPages: 2 }));
    fixture.detectChanges();
    expect(text()).toContain('Страница 1 из 2 · всего 11');
  });
});
