import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';

import { AdminProduct, AdminProductStock } from '../../core/models/api.models';
import { SellerProductFormPage } from './seller-product-form-page';

function product(overrides: Partial<AdminProduct> = {}): AdminProduct {
  return {
    id: 'product-1',
    sku: 'TEST-1',
    sellerId: 'seller-1',
    name: 'Test Product',
    description: null,
    unitPrice: 10,
    currency: 'USD',
    active: true,
    availableQuantity: 4,
    lowStock: false,
    lowStockThreshold: 2,
    stockVersion: 7,
    version: 1,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

function stock(overrides: Partial<AdminProductStock> = {}): AdminProductStock {
  return {
    productId: 'product-1',
    onHand: 4,
    reserved: 0,
    available: 4,
    lowStockThreshold: 2,
    lowStock: false,
    stockVersion: 7,
    updatedAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

describe('SellerProductFormPage', () => {
  let fixture: ComponentFixture<SellerProductFormPage>;
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [SellerProductFormPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ productId: 'product-1' }) } },
        },
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(SellerProductFormPage);
  });

  afterEach(() => {
    httpMock.verify();
  });

  function loadProduct(): void {
    fixture.detectChanges();
    httpMock.expectOne('/api/seller/products/product-1').flush(product());
    httpMock.expectOne('/api/seller/products/product-1/stock').flush(stock());
    fixture.detectChanges();
    httpMock.expectOne('/api/seller/products/product-1/images').flush([]);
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

  it('sends a stocktake reason and refreshes available stock', () => {
    loadProduct();
    setInput('seller-stock-on-hand', '5');
    setInput('seller-stock-take-reason', 'Stocktake');
    fixture.detectChanges();
    clickButton('Установить остаток');

    const request = httpMock.expectOne('/api/seller/products/product-1/stock');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ onHand: 5, reason: 'Stocktake', stockVersion: 7 });
    request.flush(stock({ onHand: 5, available: 5, stockVersion: 8 }));
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Остаток обновлён.');
    expect(text).toContain('Доступно сейчас');
    expect((fixture.nativeElement as HTMLElement).querySelector('#seller-stock-on-hand') as HTMLInputElement).toBeTruthy();
    expect((fixture.nativeElement.querySelector('#seller-stock-on-hand') as HTMLInputElement).value).toBe('5');
    expect((fixture.nativeElement.querySelector('#seller-stock-take-reason') as HTMLInputElement).value).toBe('');
    expect(text).toContain('5 шт.');
  });

  it('requires a stocktake reason and clears the previous success message on validation errors', () => {
    loadProduct();
    setInput('seller-stock-on-hand', '5');
    setInput('seller-stock-take-reason', 'Stocktake');
    fixture.detectChanges();
    clickButton('Установить остаток');
    httpMock
      .expectOne('/api/seller/products/product-1/stock')
      .flush(stock({ onHand: 5, available: 5, stockVersion: 8 }));
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Остаток обновлён.');

    setInput('seller-stock-on-hand', '6');
    fixture.detectChanges();
    clickButton('Установить остаток');
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Укажите причину переучёта.');
    expect(text).not.toContain('Остаток обновлён.');
    httpMock.expectNone('/api/seller/products/product-1/stock');
  });
});
