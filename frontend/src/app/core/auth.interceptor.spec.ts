import {
  HttpClient,
  HttpErrorResponse,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { authInterceptor } from './auth.interceptor';
import { credentialsInterceptor } from './credentials.interceptor';
import {
  Customer,
  CustomerAuthResponse,
  Seller,
  SellerAuthResponse,
} from './models/api.models';
import { SessionService } from './session.service';

function customer(overrides: Partial<Customer> = {}): Customer {
  return {
    customerId: 'customer-1',
    email: 'buyer@example.com',
    name: 'Test Buyer',
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

function seller(overrides: Partial<Seller> = {}): Seller {
  return {
    sellerId: 'seller-1',
    name: 'Test Seller',
    email: 'seller@example.com',
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

function customerAuth(accessToken = 'customer-token'): CustomerAuthResponse {
  return {
    accessToken,
    tokenType: 'Bearer',
    expiresIn: 900,
    customer: customer(),
  };
}

function sellerAuth(accessToken = 'seller-token'): SellerAuthResponse {
  return {
    accessToken,
    tokenType: 'Bearer',
    expiresIn: 900,
    seller: seller(),
  };
}

describe('authInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;
  let session: SessionService;
  let router: { url: string; navigate: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    router = { url: '/', navigate: vi.fn().mockResolvedValue(true) };
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([credentialsInterceptor, authInterceptor])),
        provideHttpClientTesting(),
        { provide: Router, useValue: router },
      ],
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
    session = TestBed.inject(SessionService);
  });

  afterEach(() => {
    httpMock.verify();
    vi.restoreAllMocks();
  });

  function seedCustomer(token = 'customer-token'): void {
    session.login({ email: 'buyer@example.com', password: 'secret1' }).subscribe();
    const request = httpMock.expectOne('/api/auth/login');
    expect(request.request.headers.has('Authorization')).toBe(false);
    request.flush(customerAuth(token));
  }

  function seedSeller(token = 'seller-token'): void {
    session.sellerLogin({ email: 'seller@example.com', password: 'secret1' }).subscribe();
    const request = httpMock.expectOne('/api/seller/auth/login');
    expect(request.request.headers.has('Authorization')).toBe(false);
    request.flush(sellerAuth(token));
  }

  it('attaches the customer bearer token and cookies to protected customer requests', () => {
    seedCustomer('customer-token');
    let result: unknown;
    http.get('/api/me').subscribe((value) => (result = value));

    const request = httpMock.expectOne('/api/me');
    expect(request.request.headers.get('Authorization')).toBe('Bearer customer-token');
    expect(request.request.withCredentials).toBe(true);
    request.flush(customer());

    expect(result).toEqual(customer());
  });

  it('attaches the seller bearer token to protected seller requests', () => {
    seedCustomer('customer-token');
    seedSeller('seller-token');

    http.get('/api/me').subscribe();
    const me = httpMock.expectOne('/api/me');
    expect(me.request.headers.get('Authorization')).toBe('Bearer customer-token');
    me.flush(customer());

    let result: unknown;
    http.get('/api/seller/products').subscribe((value) => (result = value));
    const sellerRequest = httpMock.expectOne('/api/seller/products');
    expect(sellerRequest.request.headers.get('Authorization')).toBe('Bearer seller-token');
    expect(sellerRequest.request.withCredentials).toBe(true);
    sellerRequest.flush({ items: [] });

    expect(result).toEqual({ items: [] });
  });

  it('does not attach tokens to public, auth, admin or seller-auth endpoints', () => {
    seedCustomer('customer-token');
    seedSeller('seller-token');

    const endpoints: Array<{ method: string; url: string; body?: unknown }> = [
      { method: 'GET', url: '/api/products' },
      { method: 'GET', url: '/api/products/product-1' },
      { method: 'POST', url: '/api/products/lookup', body: { productIds: [] } },
      { method: 'POST', url: '/api/auth/login', body: { email: 'a@b.c', password: 'x' } },
      { method: 'POST', url: '/api/auth/register', body: {} },
      { method: 'POST', url: '/api/auth/refresh', body: {} },
      { method: 'POST', url: '/api/auth/logout', body: {} },
      { method: 'POST', url: '/api/seller/auth/login', body: {} },
      { method: 'POST', url: '/api/seller/auth/refresh', body: {} },
      { method: 'POST', url: '/api/seller/auth/logout', body: {} },
      { method: 'GET', url: '/api/admin/payments' },
      { method: 'POST', url: '/api/admin/auth/login', body: { token: 'admin' } },
    ];

    for (const endpoint of endpoints) {
      http
        .request(endpoint.method, endpoint.url, endpoint.body ? { body: endpoint.body } : {})
        .subscribe();
      const request = httpMock.expectOne(endpoint.url);
      expect(request.request.headers.has('Authorization')).toBe(false);
      expect(request.request.withCredentials).toBe(true);
      request.flush({});
    }
  });

  it('refreshes the customer token on 401 and retries the original request once', () => {
    seedCustomer('expired-token');
    let result: unknown;
    let caught: unknown;

    http.get('/api/me').subscribe({
      next: (value) => (result = value),
      error: (error: unknown) => (caught = error),
    });
    const original = httpMock.expectOne('/api/me');
    expect(original.request.headers.get('Authorization')).toBe('Bearer expired-token');
    original.flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });

    const refresh = httpMock.expectOne('/api/auth/refresh');
    expect(refresh.request.method).toBe('POST');
    expect(refresh.request.headers.has('Authorization')).toBe(false);
    expect(refresh.request.withCredentials).toBe(true);
    httpMock.expectNone('/api/seller/auth/refresh');
    refresh.flush(customerAuth('fresh-token'));

    const retried = httpMock.expectOne('/api/me');
    expect(retried.request.headers.get('Authorization')).toBe('Bearer fresh-token');
    expect(retried.request.withCredentials).toBe(true);
    retried.flush(customer());

    expect(result).toEqual(customer());
    expect(caught).toBeUndefined();
    expect(session.accessTokenFor('customer')).toBe('fresh-token');
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('refreshes the seller token on 401 and retries the original request once', () => {
    seedCustomer('customer-token');
    seedSeller('expired-seller-token');
    let result: unknown;

    http.get('/api/seller/products').subscribe((value) => (result = value));
    const original = httpMock.expectOne('/api/seller/products');
    expect(original.request.headers.get('Authorization')).toBe('Bearer expired-seller-token');
    original.flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });

    const refresh = httpMock.expectOne('/api/seller/auth/refresh');
    expect(refresh.request.method).toBe('POST');
    expect(refresh.request.headers.has('Authorization')).toBe(false);
    expect(refresh.request.withCredentials).toBe(true);
    httpMock.expectNone('/api/auth/refresh');
    refresh.flush(sellerAuth('fresh-seller-token'));

    const retried = httpMock.expectOne('/api/seller/products');
    expect(retried.request.headers.get('Authorization')).toBe('Bearer fresh-seller-token');
    retried.flush({ items: [] });

    expect(result).toEqual({ items: [] });
    expect(session.accessTokenFor('seller')).toBe('fresh-seller-token');
    expect(session.accessTokenFor('customer')).toBe('customer-token');
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('does not retry again when the retried request also returns 401', () => {
    seedCustomer('expired-token');
    let caught: unknown;

    http.get('/api/orders').subscribe({
      error: (error: unknown) => (caught = error),
    });
    httpMock
      .expectOne('/api/orders')
      .flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });

    const refresh = httpMock.expectOne('/api/auth/refresh');
    refresh.flush(customerAuth('fresh-token'));

    const retried = httpMock.expectOne('/api/orders');
    expect(retried.request.headers.get('Authorization')).toBe('Bearer fresh-token');
    retried.flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });

    expect(caught).toBeInstanceOf(HttpErrorResponse);
    expect((caught as HttpErrorResponse).status).toBe(401);
    httpMock.expectNone('/api/auth/refresh');
    httpMock.expectNone('/api/orders');
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('shares one refresh for concurrent customer 401s and retries both requests', () => {
    seedCustomer('expired-token');
    const results: Record<string, unknown> = {};
    http.get('/api/orders').subscribe((value) => (results['orders'] = value));
    http.get('/api/me').subscribe((value) => (results['me'] = value));

    const orders = httpMock.expectOne('/api/orders');
    const me = httpMock.expectOne('/api/me');
    orders.flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });
    me.flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });

    const refreshes = httpMock.match('/api/auth/refresh');
    expect(refreshes).toHaveLength(1);
    refreshes[0].flush(customerAuth('fresh-token'));

    const retriedOrders = httpMock.expectOne('/api/orders');
    const retriedMe = httpMock.expectOne('/api/me');
    expect(retriedOrders.request.headers.get('Authorization')).toBe('Bearer fresh-token');
    expect(retriedMe.request.headers.get('Authorization')).toBe('Bearer fresh-token');
    retriedOrders.flush({ items: [] });
    retriedMe.flush(customer());

    expect(results['orders']).toEqual({ items: [] });
    expect(results['me']).toEqual(customer());
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('shares one refresh for concurrent seller 401s and retries both requests', () => {
    seedSeller('expired-seller-token');
    const results: Record<string, unknown> = {};
    http.get('/api/seller/products').subscribe((value) => (results['products'] = value));
    http.get('/api/seller/orders').subscribe((value) => (results['orders'] = value));

    const products = httpMock.expectOne('/api/seller/products');
    const orders = httpMock.expectOne('/api/seller/orders');
    products.flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });
    orders.flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });

    const refreshes = httpMock.match('/api/seller/auth/refresh');
    expect(refreshes).toHaveLength(1);
    refreshes[0].flush(sellerAuth('fresh-seller-token'));

    const retriedProducts = httpMock.expectOne('/api/seller/products');
    const retriedOrders = httpMock.expectOne('/api/seller/orders');
    expect(retriedProducts.request.headers.get('Authorization')).toBe('Bearer fresh-seller-token');
    expect(retriedOrders.request.headers.get('Authorization')).toBe('Bearer fresh-seller-token');
    retriedProducts.flush({ items: [] });
    retriedOrders.flush({ items: [] });

    expect(results['products']).toEqual({ items: [] });
    expect(results['orders']).toEqual({ items: [] });
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('clears the customer session and redirects from guarded account routes on failed refresh', () => {
    router.url = '/account/profile';
    seedCustomer('expired-token');
    let caught: unknown;

    http.get('/api/orders').subscribe({
      error: (error: unknown) => (caught = error),
    });
    httpMock
      .expectOne('/api/orders')
      .flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });

    const refresh = httpMock.expectOne('/api/auth/refresh');
    refresh.flush(
      { code: 'unauthorized', detail: 'Expired refresh cookie' },
      { status: 401, statusText: 'Unauthorized' },
    );

    expect(caught).toBeInstanceOf(HttpErrorResponse);
    expect((caught as HttpErrorResponse).status).toBe(401);
    expect(session.accessTokenFor('customer')).toBeNull();
    expect(session.customer()).toBeNull();
    expect(session.customerLoaded()).toBe(true);
    expect(router.navigate).toHaveBeenCalledWith(['/login'], {
      queryParams: { returnUrl: '/account/profile' },
    });
    httpMock.expectNone('/api/orders');
  });

  it('clears the customer session on failed refresh without redirecting outside account routes', () => {
    router.url = '/';
    seedCustomer('expired-token');
    let caught: unknown;

    http.get('/api/orders').subscribe({
      error: (error: unknown) => (caught = error),
    });
    httpMock
      .expectOne('/api/orders')
      .flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });
    httpMock
      .expectOne('/api/auth/refresh')
      .flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });

    expect(caught).toBeInstanceOf(HttpErrorResponse);
    expect(session.accessTokenFor('customer')).toBeNull();
    expect(session.customer()).toBeNull();
    expect(session.customerLoaded()).toBe(true);
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('clears the seller session and redirects from guarded seller routes on failed refresh', () => {
    router.url = '/seller/products';
    seedSeller('expired-seller-token');
    let caught: unknown;

    http.get('/api/seller/products').subscribe({
      error: (error: unknown) => (caught = error),
    });
    httpMock
      .expectOne('/api/seller/products')
      .flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });
    httpMock
      .expectOne('/api/seller/auth/refresh')
      .flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });

    expect(caught).toBeInstanceOf(HttpErrorResponse);
    expect(session.accessTokenFor('seller')).toBeNull();
    expect(session.seller()).toBeNull();
    expect(session.sellerLoaded()).toBe(true);
    expect(router.navigate).toHaveBeenCalledWith(['/seller/login'], {
      queryParams: { returnUrl: '/seller/products' },
    });
    httpMock.expectNone('/api/seller/products');
  });

  it('does not redirect sellers already on the seller login route', () => {
    router.url = '/seller/login';
    seedSeller('expired-seller-token');

    http.get('/api/seller/me').subscribe({ error: () => undefined });
    httpMock
      .expectOne('/api/seller/me')
      .flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });
    httpMock
      .expectOne('/api/seller/auth/refresh')
      .flush({ code: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });

    expect(session.seller()).toBeNull();
    expect(session.accessTokenFor('seller')).toBeNull();
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('does not refresh, attach tokens or redirect when refresh or public endpoints return 401', () => {
    seedCustomer('customer-token');
    seedSeller('seller-token');
    router.url = '/account';

    let customerRefreshError: unknown;
    http.post('/api/auth/refresh', {}).subscribe({
      error: (error: unknown) => (customerRefreshError = error),
    });
    const customerRefresh = httpMock.expectOne('/api/auth/refresh');
    expect(customerRefresh.request.headers.has('Authorization')).toBe(false);
    customerRefresh.flush({}, { status: 401, statusText: 'Unauthorized' });
    expect((customerRefreshError as HttpErrorResponse).status).toBe(401);

    let sellerRefreshError: unknown;
    http.post('/api/seller/auth/refresh', {}).subscribe({
      error: (error: unknown) => (sellerRefreshError = error),
    });
    const sellerRefresh = httpMock.expectOne('/api/seller/auth/refresh');
    expect(sellerRefresh.request.headers.has('Authorization')).toBe(false);
    sellerRefresh.flush({}, { status: 401, statusText: 'Unauthorized' });
    expect((sellerRefreshError as HttpErrorResponse).status).toBe(401);

    let productsError: unknown;
    http.get('/api/products').subscribe({
      error: (error: unknown) => (productsError = error),
    });
    const products = httpMock.expectOne('/api/products');
    expect(products.request.headers.has('Authorization')).toBe(false);
    products.flush({}, { status: 401, statusText: 'Unauthorized' });
    expect((productsError as HttpErrorResponse).status).toBe(401);

    httpMock.expectNone('/api/auth/refresh');
    httpMock.expectNone('/api/seller/auth/refresh');
    expect(router.navigate).not.toHaveBeenCalled();
    expect(session.customer()).not.toBeNull();
    expect(session.seller()).not.toBeNull();
  });
});
