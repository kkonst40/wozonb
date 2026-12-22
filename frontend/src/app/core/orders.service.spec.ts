import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { CreateOrderResult, OrdersService } from './orders.service';

describe('OrdersService', () => {
  let service: OrdersService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(OrdersService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  const orderBody = {
    id: 'order-1',
    customerId: 'customer-1',
    paymentMethodId: 'method-1',
    status: 'PENDING',
    currency: 'USD',
    totalAmount: 42.5,
    createdAt: '2026-01-01T00:00:00Z',
    cancellationReason: null,
    items: [],
  };
  const request = {
    paymentMethodId: 'method-1',
    currency: 'USD',
    items: [{ productId: 'product-1', quantity: 1 }],
  };

  it('marks a new order (201) as created and sends Idempotency-Key', () => {
    let result: CreateOrderResult | undefined;
    service.create(request, 'order-key').subscribe((value) => {
      result = value;
    });

    const httpRequest = httpMock.expectOne('/api/orders');
    expect(httpRequest.request.method).toBe('POST');
    expect(httpRequest.request.headers.get('Idempotency-Key')).toBe('order-key');
    expect(httpRequest.request.body).toEqual(request);
    httpRequest.flush(orderBody, { status: 201, statusText: 'Created' });

    expect(result).toEqual({ order: orderBody, created: true });
  });

  it('marks an idempotent replay (200) as not created', () => {
    let result: CreateOrderResult | undefined;
    service.create(request, 'order-key').subscribe((value) => {
      result = value;
    });

    const httpRequest = httpMock.expectOne('/api/orders');
    httpRequest.flush(orderBody, { status: 200, statusText: 'OK' });

    expect(result).toEqual({ order: orderBody, created: false });
  });
});
