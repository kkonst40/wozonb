import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { CartService } from './cart.service';
import { Cart, Customer, Product } from './models/api.models';
import { SessionService } from './session.service';

function product(id: string, price = 10): Product {
  return {
    id,
    sku: `SKU-${id}`,
    sellerId: 'seller',
    name: `Product ${id}`,
    description: null,
    unitPrice: price,
    currency: 'USD',
    active: true,
    availableQuantity: 5,
    lowStock: false,
  };
}

function customer(customerId = 'customer-1'): Customer {
  return {
    customerId,
    email: `${customerId}@example.com`,
    name: 'Test Customer',
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  };
}

function serverCart(overrides: Partial<Cart> = {}): Cart {
  return {
    items: [],
    totalQuantity: 0,
    totalAmount: 0,
    currency: null,
    updatedAt: null,
    ...overrides,
  };
}

function cartWith(products: Product[], quantity = 1): Cart {
  return {
    items: products.map((item) => ({
      productId: item.id,
      quantity,
      available: true,
      unavailableReason: null,
      product: item,
      lineTotal: item.unitPrice * quantity,
    })),
    totalQuantity: quantity,
    totalAmount: products.reduce((sum, item) => sum + item.unitPrice * quantity, 0),
    currency: 'USD',
    updatedAt: '2026-12-20T12:00:00Z',
  };
}

describe('CartService', () => {
  let cart: CartService;
  let session: SessionService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    session = TestBed.inject(SessionService);
    cart = TestBed.inject(CartService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('adds, updates and removes lines locally for guests and persists them', () => {
    cart.add(product('a'), 2);
    cart.add(product('a'), 1);
    cart.add(product('b', 5));

    expect(cart.totalQuantity()).toBe(4);
    expect(cart.totalAmount()).toBe(35);
    expect(cart.currency()).toBe('USD');
    expect(JSON.parse(localStorage.getItem('order-demo-cart-v1') ?? '[]')).toEqual([
      { productId: 'a', quantity: 3 },
      { productId: 'b', quantity: 1 },
    ]);
    expect(cart.items()[0]).toMatchObject({
      productId: 'a',
      available: true,
      unavailableReason: null,
      lineTotal: 30,
    });

    cart.setQuantity('a', 0);
    expect(cart.items().map((line) => line.productId)).toEqual(['b']);

    cart.clear();
    expect(cart.isEmpty()).toBe(true);
  });

  it('merges the local cart on login, clears it and loads enriched server lines', () => {
    const coffee = product('a', 21.25);
    cart.add(coffee, 2);
    expect(JSON.parse(localStorage.getItem('order-demo-cart-v1') ?? '[]')).toHaveLength(1);

    session.customer.set(customer());
    cart.syncSession();

    expect(cart.loading()).toBe(true);
    const lookup = httpMock.expectOne('/api/products/lookup');
    expect(lookup.request.method).toBe('POST');
    expect(lookup.request.body).toEqual({ productIds: ['a'] });
    lookup.flush({ items: [coffee] });
    const merge = httpMock.expectOne('/api/cart/merge');
    expect(merge.request.method).toBe('POST');
    expect(merge.request.body).toEqual({
      items: [{ productId: 'a', quantity: 2 }],
    });
    merge.flush(
      serverCart({
        ...cartWith([coffee], 2),
      }),
    );

    expect(cart.loading()).toBe(false);
    expect(cart.error()).toBeNull();
    expect(cart.items()).toHaveLength(1);
    expect(cart.items()[0]).toMatchObject({
      productId: 'a',
      name: coffee.name,
      sku: coffee.sku,
      quantity: 2,
      available: true,
      lineTotal: 42.5,
    });
    expect(cart.totalQuantity()).toBe(2);
    expect(cart.totalAmount()).toBe(42.5);
    expect(localStorage.getItem('order-demo-cart-v1')).toBe('[]');
  });

  it('refreshes guest prices and availability from the public catalog lookup', () => {
    const coffee = product('a', 21.25);
    cart.add(coffee, 2);
    expect(JSON.parse(localStorage.getItem('order-demo-cart-v1') ?? '[]')).toEqual([
      { productId: 'a', quantity: 2 },
    ]);

    cart.reload();
    expect(cart.loading()).toBe(true);
    const lookup = httpMock.expectOne('/api/products/lookup');
    expect(lookup.request.method).toBe('POST');
    expect(lookup.request.body).toEqual({ productIds: ['a'] });
    lookup.flush({
      items: [{ ...coffee, name: 'Coffee New', unitPrice: 25 }],
    });

    expect(cart.loading()).toBe(false);
    expect(cart.items()[0]).toMatchObject({
      productId: 'a',
      name: 'Coffee New',
      unitPrice: 25,
      quantity: 2,
      available: true,
      unavailableReason: null,
      lineTotal: 50,
    });
    expect(cart.totalAmount()).toBe(50);

    cart.setQuantity('a', 6);
    expect(cart.items()[0]).toMatchObject({
      available: false,
      unavailableReason: 'insufficient_stock',
      availableQuantity: 5,
      lineTotal: null,
    });
    expect(cart.totalAmount()).toBe(0);
    expect(cart.hasUnavailableItems()).toBe(true);
    expect(cart.hasAvailableItems()).toBe(false);
  });

  it('marks missing, inactive and out-of-stock guest lines unavailable', () => {
    const coffee = product('a', 21.25);
    const tea = product('b', 8.5);
    const mug = product('c', 12);
    cart.add(coffee, 1);
    cart.add(tea, 1);
    cart.add(mug, 1);

    cart.reload();
    const lookup = httpMock.expectOne('/api/products/lookup');
    lookup.flush({
      items: [
        { ...tea, active: false },
        { ...mug, availableQuantity: 0 },
      ],
    });

    expect(cart.items().map((line) => line.unavailableReason)).toEqual([
      'product_not_found',
      'product_inactive',
      'out_of_stock',
    ]);
    expect(cart.items()[0]).toMatchObject({
      name: 'Товар недоступен',
      unitPrice: null,
      lineTotal: null,
    });
    expect(cart.totalQuantity()).toBe(3);
    expect(cart.totalAmount()).toBe(0);
    expect(cart.currency()).toBe('USD');
  });

  it('migrates legacy localStorage snapshots to live lookup data', () => {
    localStorage.setItem(
      'order-demo-cart-v1',
      JSON.stringify([
        {
          productId: 'a',
          sku: 'OLD-SKU',
          name: 'Old snapshot name',
          unitPrice: 1,
          currency: 'USD',
          quantity: 2,
        },
      ]),
    );
    const freshCart = TestBed.runInInjectionContext(() => new CartService());

    freshCart.reload();
    const lookup = httpMock.expectOne('/api/products/lookup');
    expect(lookup.request.body).toEqual({ productIds: ['a'] });
    lookup.flush({
      items: [{ ...product('a', 42), name: 'Live name', sku: 'LIVE-SKU' }],
    });

    expect(freshCart.items()[0]).toMatchObject({
      productId: 'a',
      name: 'Live name',
      sku: 'LIVE-SKU',
      unitPrice: 42,
      lineTotal: 84,
    });
    expect(freshCart.totalAmount()).toBe(84);

    freshCart.setQuantity('a', 3);
    expect(JSON.parse(localStorage.getItem('order-demo-cart-v1') ?? '[]')).toEqual([
      { productId: 'a', quantity: 3 },
    ]);
  });

  it('clears undeletable local lines and falls back to the server cart on permanent merge rejection', () => {
    const coffee = product('a', 21.25);
    cart.add(coffee, 2);

    session.customer.set(customer());
    cart.syncSession();

    httpMock.expectOne('/api/products/lookup').flush({ items: [coffee] });
    const merge = httpMock.expectOne('/api/cart/merge');
    merge.flush(
      { code: 'cart_currency_conflict', detail: 'All cart items must use the same currency' },
      { status: 409, statusText: 'Conflict' },
    );

    const fallback = httpMock.expectOne('/api/cart');
    expect(fallback.request.method).toBe('GET');
    fallback.flush(serverCart());

    expect(cart.error()).toContain('Не удалось объединить локальную корзину');
    expect(cart.error()).toContain('same currency');
    expect(JSON.parse(localStorage.getItem('order-demo-cart-v1') ?? '[]')).toHaveLength(0);
    expect(cart.isEmpty()).toBe(true);

    cart.dismissError();
    expect(cart.error()).toBeNull();
  });

  it('keeps local lines when merge fails transiently so a later retry can succeed', () => {
    const coffee = product('a', 21.25);
    cart.add(coffee, 2);

    session.customer.set(customer());
    cart.syncSession();

    httpMock.expectOne('/api/products/lookup').flush({ items: [coffee] });
    httpMock
      .expectOne('/api/cart/merge')
      .flush(
        { code: 'upstream_unavailable', detail: 'Payment? Cart upstream is unavailable' },
        { status: 503, statusText: 'Service Unavailable' },
      );
    httpMock.expectOne('/api/cart').flush(serverCart());

    expect(cart.error()).toContain('unavailable');
    expect(JSON.parse(localStorage.getItem('order-demo-cart-v1') ?? '[]')).toHaveLength(1);
  });

  it('merges only available same-currency local lines and reports skipped items', () => {
    const coffee = product('a', 21.25);
    const tea = product('b', 8.5);
    const eur = { ...product('c', 5), currency: 'EUR' };
    cart.add(coffee, 1);
    cart.add(tea, 1);
    // Simulate a legacy/edited snapshot that bypassed guest add validation.
    localStorage.setItem(
      'order-demo-cart-v1',
      JSON.stringify([
        { productId: 'a', quantity: 1 },
        { productId: 'b', quantity: 1 },
        { productId: 'c', quantity: 1 },
      ]),
    );
    const legacyCart = TestBed.runInInjectionContext(() => new CartService());

    session.customer.set(customer());
    legacyCart.syncSession();

    httpMock
      .expectOne('/api/products/lookup')
      .flush({ items: [coffee, { ...tea, active: false }, eur] });
    const merge = httpMock.expectOne('/api/cart/merge');
    expect(merge.request.body).toEqual({ items: [{ productId: 'a', quantity: 1 }] });
    merge.flush(cartWith([coffee], 1));

    expect(legacyCart.error()).toContain('не перенесены из локальной корзины');
    expect(JSON.parse(localStorage.getItem('order-demo-cart-v1') ?? '[]')).toHaveLength(0);
  });

  it('rejects mixing currencies in the guest cart and flags legacy mixed lines', () => {
    const coffee = product('a', 21.25);
    const eur = { ...product('b', 5), currency: 'EUR' };
    cart.add(coffee, 1);
    cart.add(eur, 1);

    expect(cart.error()).toContain('одной валюте');
    expect(cart.items().map((line) => line.productId)).toEqual(['a']);
    expect(JSON.parse(localStorage.getItem('order-demo-cart-v1') ?? '[]')).toEqual([
      { productId: 'a', quantity: 1 },
    ]);

    localStorage.setItem(
      'order-demo-cart-v1',
      JSON.stringify([
        { productId: 'a', quantity: 1 },
        { productId: 'b', quantity: 1 },
      ]),
    );
    const freshCart = TestBed.runInInjectionContext(() => new CartService());
    freshCart.reload();
    httpMock.expectOne('/api/products/lookup').flush({ items: [coffee, eur] });

    expect(freshCart.items()[1]).toMatchObject({
      productId: 'b',
      currency: 'EUR',
      available: false,
      unavailableReason: 'currency_conflict',
      lineTotal: null,
    });
    expect(freshCart.totalAmount()).toBe(21.25);
    expect(freshCart.currency()).toBe('USD');
  });

  it('normalizes duplicate and invalid legacy localStorage lines', () => {
    localStorage.setItem(
      'order-demo-cart-v1',
      JSON.stringify([
        { productId: 'a', quantity: 2 },
        { productId: 'a', quantity: 3 },
        { productId: 'b', quantity: Number.NaN },
        { productId: '', quantity: 1 },
      ]),
    );
    const freshCart = TestBed.runInInjectionContext(() => new CartService());
    freshCart.reload();
    httpMock
      .expectOne('/api/products/lookup')
      .flush({ items: [product('a', 10)] });
    expect(freshCart.items().map((line) => ({ id: line.productId, qty: line.quantity }))).toEqual([
      { id: 'a', qty: 5 },
    ]);
    freshCart.setQuantity('a', 6);
    expect(JSON.parse(localStorage.getItem('order-demo-cart-v1') ?? '[]')).toEqual([
      { productId: 'a', quantity: 6 },
    ]);
  });

  it('loads the server cart and serializes add, set, remove and clear responses', () => {
    const coffee = product('a', 21.25);
    session.customer.set(customer());
    cart.syncSession();

    const load = httpMock.expectOne('/api/cart');
    expect(load.request.method).toBe('GET');
    load.flush(serverCart());

    cart.add(coffee, 2);
    expect(cart.busy()).toBe(true);
    const add = httpMock.expectOne('/api/cart/items');
    expect(add.request.method).toBe('POST');
    expect(add.request.body).toEqual({ productId: 'a', quantity: 2 });
    add.flush(cartWith([coffee], 2));
    expect(cart.busy()).toBe(false);
    expect(cart.totalAmount()).toBe(42.5);

    cart.setQuantity('a', 3);
    const set = httpMock.expectOne('/api/cart/items/a');
    expect(set.request.method).toBe('PUT');
    expect(set.request.body).toEqual({ quantity: 3 });
    set.flush(cartWith([coffee], 3));
    expect(cart.totalQuantity()).toBe(3);
    expect(cart.totalAmount()).toBe(63.75);

    cart.remove('a');
    const remove = httpMock.expectOne('/api/cart/items/a');
    expect(remove.request.method).toBe('DELETE');
    remove.flush(serverCart());
    expect(cart.isEmpty()).toBe(true);

    cart.add(coffee, 1);
    httpMock.expectOne('/api/cart/items').flush(cartWith([coffee]));
    cart.clear();
    const clear = httpMock.expectOne('/api/cart');
    expect(clear.request.method).toBe('DELETE');
    clear.flush(serverCart());
    expect(cart.isEmpty()).toBe(true);
  });

  it('maps unavailable server lines without counting them into totals', () => {
    const coffee = product('a', 21.25);
    session.customer.set(customer());
    cart.syncSession();
    httpMock.expectOne('/api/cart').flush(serverCart());

    cart.add(coffee, 5);
    const add = httpMock.expectOne('/api/cart/items');
    add.flush({
      items: [
        {
          productId: coffee.id,
          quantity: 5,
          available: false,
          unavailableReason: 'insufficient_stock',
          product: { ...coffee, availableQuantity: 2 },
          lineTotal: null,
        },
        {
          productId: 'missing',
          quantity: 1,
          available: false,
          unavailableReason: 'product_not_found',
          product: null,
          lineTotal: null,
        },
      ],
      totalQuantity: 6,
      totalAmount: 0,
      currency: 'USD',
      updatedAt: '2026-12-20T12:00:00Z',
    });

    expect(cart.hasUnavailableItems()).toBe(true);
    expect(cart.hasAvailableItems()).toBe(false);
    expect(cart.totalQuantity()).toBe(6);
    expect(cart.totalAmount()).toBe(0);
    expect(cart.items()[0]).toMatchObject({
      available: false,
      unavailableReason: 'insufficient_stock',
      lineTotal: null,
      availableQuantity: 2,
    });
    expect(cart.items()[1]).toMatchObject({
      productId: 'missing',
      name: 'Товар недоступен',
      unitPrice: null,
      available: false,
      unavailableReason: 'product_not_found',
    });
  });

  it('surfaces cart errors and keeps the previous server cart state', () => {
    const coffee = product('a', 21.25);
    session.customer.set(customer());
    cart.syncSession();
    httpMock.expectOne('/api/cart').flush(cartWith([coffee], 2));

    cart.add(coffee, 999);
    const add = httpMock.expectOne('/api/cart/items');
    add.flush(
      { code: 'cart_quantity_exceeded', detail: 'Quantity would exceed 999' },
      { status: 409, statusText: 'Conflict' },
    );

    expect(cart.busy()).toBe(false);
    expect(cart.error()).toBe('Quantity would exceed 999');
    expect(cart.totalQuantity()).toBe(2);
    expect(cart.hasAvailableItems()).toBe(true);
  });

  it('resets the cart after an order and returns to local mode on logout', () => {
    const coffee = product('a', 21.25);
    session.customer.set(customer());
    cart.syncSession();
    httpMock.expectOne('/api/cart').flush(cartWith([coffee], 2));

    cart.resetAfterOrder();
    expect(cart.isEmpty()).toBe(true);
    expect(cart.totalQuantity()).toBe(0);

    session.customer.set(null);
    cart.syncSession();
    expect(cart.isEmpty()).toBe(true);
    expect(cart.items()).toEqual([]);
  });

  it('reacts to session customer changes through the signal effect', () => {
    session.customer.set(customer());
    TestBed.tick();
    const load = httpMock.expectOne('/api/cart');
    load.flush(serverCart());
    expect(cart.isEmpty()).toBe(true);
  });
});
