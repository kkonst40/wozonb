import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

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

describe('SessionService', () => {
  let session: SessionService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    session = TestBed.inject(SessionService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
    vi.restoreAllMocks();
  });

  function loginCustomer(token = 'customer-token'): void {
    session.login({ email: 'buyer@example.com', password: 'secret1' }).subscribe();
    const request = httpMock.expectOne('/api/auth/login');
    expect(request.request.method).toBe('POST');
    request.flush(customerAuth(token));
  }

  function loginSeller(token = 'seller-token'): void {
    session.sellerLogin({ email: 'seller@example.com', password: 'secret1' }).subscribe();
    const request = httpMock.expectOne('/api/seller/auth/login');
    expect(request.request.method).toBe('POST');
    request.flush(sellerAuth(token));
  }

  it('stores the customer access token and profile in memory on login', () => {
    let result: Customer | undefined;
    session
      .login({ email: 'buyer@example.com', password: 'secret1' })
      .subscribe((value) => (result = value));

    const request = httpMock.expectOne('/api/auth/login');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      email: 'buyer@example.com',
      password: 'secret1',
    });
    request.flush(customerAuth('access-1'));

    expect(result).toEqual(customer());
    expect(session.accessTokenFor('customer')).toBe('access-1');
    expect(session.accessTokenFor('seller')).toBeNull();
    expect(session.customer()).toEqual(customer());
    expect(session.customerLoaded()).toBe(true);
  });

  it('stores the customer access token and profile in memory on register', () => {
    let result: Customer | undefined;
    session
      .register({ email: 'new@example.com', name: 'New Buyer', password: 'secret1' })
      .subscribe((value) => (result = value));

    const request = httpMock.expectOne('/api/auth/register');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      email: 'new@example.com',
      name: 'New Buyer',
      password: 'secret1',
    });
    request.flush({
      accessToken: 'register-token',
      tokenType: 'Bearer',
      expiresIn: 900,
      customer: customer({ customerId: 'customer-2', email: 'new@example.com', name: 'New Buyer' }),
    });

    expect(result?.customerId).toBe('customer-2');
    expect(session.accessTokenFor('customer')).toBe('register-token');
    expect(session.customer()?.email).toBe('new@example.com');
    expect(session.customerLoaded()).toBe(true);
  });

  it('stores the seller access token and profile in memory on sellerLogin', () => {
    let result: Seller | undefined;
    session
      .sellerLogin({ email: 'seller@example.com', password: 'secret1' })
      .subscribe((value) => (result = value));

    const request = httpMock.expectOne('/api/seller/auth/login');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      email: 'seller@example.com',
      password: 'secret1',
    });
    request.flush(sellerAuth('seller-access-1'));

    expect(result).toEqual(seller());
    expect(session.accessTokenFor('seller')).toBe('seller-access-1');
    expect(session.accessTokenFor('customer')).toBeNull();
    expect(session.seller()).toEqual(seller());
    expect(session.sellerLoaded()).toBe(true);
  });

  it('posts logout and clears the customer session', () => {
    loginCustomer('access-1');
    let completed = false;
    session.logout().subscribe({
      next: () => (completed = true),
      complete: () => (completed = true),
    });

    const request = httpMock.expectOne('/api/auth/logout');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({});
    request.flush(null, { status: 204, statusText: 'No Content' });

    expect(completed).toBe(true);
    expect(session.accessTokenFor('customer')).toBeNull();
    expect(session.customer()).toBeNull();
    expect(session.customerLoaded()).toBe(true);
  });

  it('clears the customer session locally even when logout fails', () => {
    loginCustomer('access-1');
    let completed = false;
    session.logout().subscribe({
      next: () => (completed = true),
      error: () => {
        throw new Error('logout should not surface errors');
      },
    });

    const request = httpMock.expectOne('/api/auth/logout');
    request.flush(
      { code: 'upstream_unavailable', detail: 'BFF unavailable' },
      { status: 503, statusText: 'Service Unavailable' },
    );

    expect(completed).toBe(true);
    expect(session.accessTokenFor('customer')).toBeNull();
    expect(session.customer()).toBeNull();
    expect(session.customerLoaded()).toBe(true);
  });

  it('clears the seller session locally even when sellerLogout fails', () => {
    loginSeller('seller-access-1');
    let completed = false;
    session.sellerLogout().subscribe({
      next: () => (completed = true),
      error: () => {
        throw new Error('sellerLogout should not surface errors');
      },
    });

    const request = httpMock.expectOne('/api/seller/auth/logout');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({});
    request.flush(
      { code: 'upstream_unavailable', detail: 'BFF unavailable' },
      { status: 503, statusText: 'Service Unavailable' },
    );

    expect(completed).toBe(true);
    expect(session.accessTokenFor('seller')).toBeNull();
    expect(session.seller()).toBeNull();
    expect(session.sellerLoaded()).toBe(true);
  });

  it('keeps customer and seller sessions independent', () => {
    loginCustomer('customer-token');
    loginSeller('seller-token');

    expect(session.accessTokenFor('customer')).toBe('customer-token');
    expect(session.accessTokenFor('seller')).toBe('seller-token');

    session.logout().subscribe();
    httpMock.expectOne('/api/auth/logout').flush(null, { status: 204, statusText: 'No Content' });

    expect(session.accessTokenFor('customer')).toBeNull();
    expect(session.customer()).toBeNull();
    expect(session.accessTokenFor('seller')).toBe('seller-token');
    expect(session.seller()).toEqual(seller());
  });

  it('never writes tokens to localStorage or sessionStorage', () => {
    const setItem = vi.spyOn(Storage.prototype, 'setItem');

    loginCustomer('secret-access-token');
    loginSeller('secret-seller-token');
    session.logout().subscribe();
    httpMock.expectOne('/api/auth/logout').flush(null, { status: 204, statusText: 'No Content' });
    session.sellerLogout().subscribe();
    httpMock
      .expectOne('/api/seller/auth/logout')
      .flush(null, { status: 204, statusText: 'No Content' });

    expect(setItem).not.toHaveBeenCalled();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it('returns false and marks customer loaded when guest refresh is unauthorized', () => {
    let result: boolean | undefined;
    session.ensureCustomer().subscribe((value) => (result = value));

    const refresh = httpMock.expectOne('/api/auth/refresh');
    expect(refresh.request.method).toBe('POST');
    expect(refresh.request.body).toEqual({});
    refresh.flush(
      { code: 'unauthorized', detail: 'No valid refresh cookie' },
      { status: 401, statusText: 'Unauthorized' },
    );

    expect(result).toBe(false);
    expect(session.accessTokenFor('customer')).toBeNull();
    expect(session.customer()).toBeNull();
    expect(session.customerLoaded()).toBe(true);

    let cached: boolean | undefined;
    session.ensureCustomer().subscribe((value) => (cached = value));
    expect(cached).toBe(false);
    httpMock.expectNone('/api/auth/refresh');
  });

  it('returns false and marks seller loaded when guest refresh is unauthorized', () => {
    let result: boolean | undefined;
    session.ensureSeller().subscribe((value) => (result = value));

    const refresh = httpMock.expectOne('/api/seller/auth/refresh');
    expect(refresh.request.method).toBe('POST');
    expect(refresh.request.body).toEqual({});
    refresh.flush(
      { code: 'unauthorized', detail: 'No valid refresh cookie' },
      { status: 401, statusText: 'Unauthorized' },
    );

    expect(result).toBe(false);
    expect(session.accessTokenFor('seller')).toBeNull();
    expect(session.seller()).toBeNull();
    expect(session.sellerLoaded()).toBe(true);

    let cached: boolean | undefined;
    session.ensureSeller().subscribe((value) => (cached = value));
    expect(cached).toBe(false);
    httpMock.expectNone('/api/seller/auth/refresh');
  });

  it('restores the customer session through refresh once and caches loaded state', () => {
    const results: boolean[] = [];
    session.ensureCustomer().subscribe((value) => results.push(value));
    session.ensureCustomer().subscribe((value) => results.push(value));

    const refreshes = httpMock.match('/api/auth/refresh');
    expect(refreshes).toHaveLength(1);
    refreshes[0].flush(customerAuth('restored-token'));

    expect(results).toEqual([true, true]);
    expect(session.accessTokenFor('customer')).toBe('restored-token');
    expect(session.customer()).toEqual(customer());
    expect(session.customerLoaded()).toBe(true);

    let cached: boolean | undefined;
    session.ensureCustomer().subscribe((value) => (cached = value));
    expect(cached).toBe(true);
    httpMock.expectNone('/api/auth/refresh');
  });

  it('restores the seller session through refresh and caches loaded state', () => {
    let result: boolean | undefined;
    session.ensureSeller().subscribe((value) => (result = value));

    const refresh = httpMock.expectOne('/api/seller/auth/refresh');
    expect(refresh.request.method).toBe('POST');
    refresh.flush(sellerAuth('restored-seller-token'));

    expect(result).toBe(true);
    expect(session.accessTokenFor('seller')).toBe('restored-seller-token');
    expect(session.seller()).toEqual(seller());
    expect(session.sellerLoaded()).toBe(true);

    let cached: boolean | undefined;
    session.ensureSeller().subscribe((value) => (cached = value));
    expect(cached).toBe(true);
    httpMock.expectNone('/api/seller/auth/refresh');
  });

  it('shares a single customer refresh request between concurrent subscribers', () => {
    const received: Customer[] = [];
    session.refreshCustomerAccess().subscribe((value) => received.push(value));
    session.refreshCustomerAccess().subscribe((value) => received.push(value));

    const refreshes = httpMock.match('/api/auth/refresh');
    expect(refreshes).toHaveLength(1);
    expect(refreshes[0].request.method).toBe('POST');
    expect(refreshes[0].request.body).toEqual({});
    refreshes[0].flush(customerAuth('fresh-token'));

    expect(received).toEqual([customer(), customer()]);
    expect(session.accessTokenFor('customer')).toBe('fresh-token');
    expect(session.customer()).toEqual(customer());

    session.refreshCustomerAccess().subscribe();
    httpMock.expectOne('/api/auth/refresh').flush(customerAuth('next-token'));
    expect(session.accessTokenFor('customer')).toBe('next-token');
  });

  it('shares a single seller refresh request between concurrent subscribers', () => {
    const received: Seller[] = [];
    session.refreshSellerAccess().subscribe((value) => received.push(value));
    session.refreshSellerAccess().subscribe((value) => received.push(value));

    const refreshes = httpMock.match('/api/seller/auth/refresh');
    expect(refreshes).toHaveLength(1);
    expect(refreshes[0].request.method).toBe('POST');
    refreshes[0].flush(sellerAuth('fresh-seller-token'));

    expect(received).toEqual([seller(), seller()]);
    expect(session.accessTokenFor('seller')).toBe('fresh-seller-token');
    expect(session.seller()).toEqual(seller());

    session.refreshSellerAccess().subscribe();
    httpMock.expectOne('/api/seller/auth/refresh').flush(sellerAuth('next-seller-token'));
    expect(session.accessTokenFor('seller')).toBe('next-seller-token');
  });

  it('changes the customer password and clears the session', () => {
    loginCustomer('access-1');
    let completed = false;
    session
      .changePassword({ currentPassword: 'oldpass1', newPassword: 'newpass1' })
      .subscribe(() => (completed = true));

    const request = httpMock.expectOne('/api/me/password');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({
      currentPassword: 'oldpass1',
      newPassword: 'newpass1',
    });
    request.flush(null, { status: 204, statusText: 'No Content' });

    expect(completed).toBe(true);
    expect(session.accessTokenFor('customer')).toBeNull();
    expect(session.customer()).toBeNull();
    expect(session.customerLoaded()).toBe(true);
  });

  it('changes the seller password and clears the session', () => {
    loginSeller('seller-access-1');
    let completed = false;
    session
      .sellerChangePassword({ currentPassword: 'oldpass1', newPassword: 'newpass1' })
      .subscribe(() => (completed = true));

    const request = httpMock.expectOne('/api/seller/me/password');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({
      currentPassword: 'oldpass1',
      newPassword: 'newpass1',
    });
    request.flush(null, { status: 204, statusText: 'No Content' });

    expect(completed).toBe(true);
    expect(session.accessTokenFor('seller')).toBeNull();
    expect(session.seller()).toBeNull();
    expect(session.sellerLoaded()).toBe(true);
  });
});
