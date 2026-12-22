import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { SellerService } from './seller.service';

describe('SellerService', () => {
  let service: SellerService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(SellerService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('lists own products with filters and pagination', () => {
    service
      .listProducts({ page: 1, size: 10, active: true, q: 'coffee', sort: 'name', direction: 'asc' })
      .subscribe();

    const request = httpMock.expectOne(
      (candidate) =>
        candidate.url === '/api/seller/products' &&
        candidate.params.get('page') === '1' &&
        candidate.params.get('size') === '10' &&
        candidate.params.get('active') === 'true' &&
        candidate.params.get('q') === 'coffee' &&
        candidate.params.get('sort') === 'name' &&
        candidate.params.get('direction') === 'asc',
    );
    expect(request.request.method).toBe('GET');
    request.flush({ items: [], page: 1, size: 10, totalElements: 0, totalPages: 0 });
  });

  it('creates and updates seller products', () => {
    service.createProduct({ sku: 'NEW', name: 'New' }).subscribe();
    const create = httpMock.expectOne('/api/seller/products');
    expect(create.request.method).toBe('POST');
    expect(create.request.body.sku).toBe('NEW');
    create.flush({ id: 'product-1' });

    service.updateProduct('product-1', { name: 'Updated', version: 0 }).subscribe();
    const update = httpMock.expectOne('/api/seller/products/product-1');
    expect(update.request.method).toBe('PUT');
    expect(update.request.body.name).toBe('Updated');
    update.flush({ id: 'product-1' });
  });

  it('sends idempotency key for stock adjustments', () => {
    service.adjustStock('product-1', { delta: 5, type: 'RESTOCK', reason: 'Delivery' }, 'adjust-key').subscribe();

    const request = httpMock.expectOne('/api/seller/products/product-1/stock/adjustments');
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get('Idempotency-Key')).toBe('adjust-key');
    expect(request.request.body.delta).toBe(5);
    request.flush({ productId: 'product-1', stockVersion: 1 });
  });

  it('loads seller orders, order detail and revenue', () => {
    service.listOrders({ page: 2, size: 5, status: 'CONFIRMED' }).subscribe();
    const list = httpMock.expectOne(
      (candidate) =>
        candidate.url === '/api/seller/orders' &&
        candidate.params.get('page') === '2' &&
        candidate.params.get('size') === '5' &&
        candidate.params.get('status') === 'CONFIRMED',
    );
    list.flush({ items: [], page: 2, size: 5, totalElements: 0, totalPages: 0 });

    service.getOrder('order-1').subscribe();
    httpMock.expectOne('/api/seller/orders/order-1').flush({ orderId: 'order-1', items: [] });

    service.getRevenue().subscribe();
    httpMock.expectOne('/api/seller/revenue').flush({ items: [] });
  });
});
