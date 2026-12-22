import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { Customer, Page, PaymentConflict } from './models/api.models';
import { AdminService } from './admin.service';

describe('AdminService', () => {
  let service: AdminService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(AdminService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('loads all customer pages for lookups', () => {
    const first: Customer = {
      customerId: 'customer-1',
      email: 'one@example.com',
      name: 'One',
      createdAt: '2026-01-01T00:00:00Z',
      updatedAt: '2026-01-01T00:00:00Z',
    };
    const second: Customer = { ...first, customerId: 'customer-2', email: 'two@example.com', name: 'Two' };
    let loaded: Customer[] = [];

    service.listAllCustomers().subscribe((items) => (loaded = items));

    httpMock.expectOne('/api/admin/customers?page=0&size=100').flush({
      items: [first],
      page: 0,
      size: 100,
      totalElements: 101,
      totalPages: 2,
    });
    httpMock.expectOne('/api/admin/customers?page=1&size=100').flush({
      items: [second],
      page: 1,
      size: 100,
      totalElements: 101,
      totalPages: 2,
    });

    expect(loaded).toEqual([first, second]);
  });

  it('lists and resolves payment conflicts', () => {
    const conflict: PaymentConflict = {
      id: 'conflict-1',
      eventId: 'event-1',
      orderId: 'order-1',
      paymentId: 'payment-1',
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
    };
    let listed: Page<PaymentConflict> | undefined;

    service
      .listPaymentConflicts({
        resolved: false,
        reason: 'SUCCEEDED_AFTER_CANCELLED',
        page: 1,
        size: 10,
      })
      .subscribe((result) => (listed = result));

    const listRequest = httpMock.expectOne(
      '/api/admin/payment-conflicts?resolved=false&reason=SUCCEEDED_AFTER_CANCELLED&page=1&size=10',
    );
    expect(listRequest.request.method).toBe('GET');
    listRequest.flush({
      items: [conflict],
      page: 1,
      size: 10,
      totalElements: 11,
      totalPages: 2,
    });
    expect(listed?.items).toEqual([conflict]);

    let resolved: PaymentConflict | undefined;
    service
      .resolvePaymentConflict(conflict.id, {
        resolution: 'REFUND_CONFIRMED',
        operator: 'ops-admin',
        note: 'Возврат выполнен',
      })
      .subscribe((result) => (resolved = result));

    const resolveRequest = httpMock.expectOne('/api/admin/payment-conflicts/conflict-1/resolve');
    expect(resolveRequest.request.method).toBe('POST');
    expect(resolveRequest.request.body).toEqual({
      resolution: 'REFUND_CONFIRMED',
      operator: 'ops-admin',
      note: 'Возврат выполнен',
    });
    resolveRequest.flush({
      ...conflict,
      resolvedAt: '2026-01-01T00:05:00Z',
      resolution: 'REFUND_CONFIRMED',
      resolvedBy: 'ops-admin',
      notes: 'Возврат выполнен',
    });
    expect(resolved?.resolution).toBe('REFUND_CONFIRMED');
  });
});
