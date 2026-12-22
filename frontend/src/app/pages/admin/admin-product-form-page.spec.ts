import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, Router, provideRouter } from '@angular/router';

import { AdminProduct, AdminProductStock, Page, Seller } from '../../core/models/api.models';
import { AdminProductFormPage } from './admin-product-form-page';

const SELLER_ID = '44444444-4444-4444-4444-444444444444';

function seller(overrides: Partial<Seller> = {}): Seller {
  return {
    sellerId: SELLER_ID,
    name: 'Nordic Roast',
    email: 'hello@nordic-roast.example.com',
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

function sellersPage(): Page<Seller> {
  return { items: [seller()], page: 0, size: 100, totalElements: 1, totalPages: 1 };
}

function product(overrides: Partial<AdminProduct> = {}): AdminProduct {
  return {
    id: 'product-1',
    sku: 'COFFEE-1',
    sellerId: SELLER_ID,
    name: 'Coffee',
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

function setInput(fixture: ComponentFixture<AdminProductFormPage>, id: string, value: string): void {
  const element = fixture.nativeElement.querySelector(`#${id}`) as HTMLInputElement;
  element.value = value;
  element.dispatchEvent(new Event('input'));
}

function clickButton(fixture: ComponentFixture<AdminProductFormPage>, label: string): void {
  const button = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find((item) =>
    item.textContent?.includes(label),
  );
  expect(button).toBeTruthy();
  button!.click();
  fixture.detectChanges();
}

describe('AdminProductFormPage', () => {
  let fixture: ComponentFixture<AdminProductFormPage>;
  let httpMock: HttpTestingController;

  afterEach(() => {
    httpMock.verify();
    vi.restoreAllMocks();
  });

  async function configure(productId: string | null): Promise<void> {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [AdminProductFormPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              paramMap: convertToParamMap(productId ? { productId } : {}),
            },
          },
        },
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AdminProductFormPage);
  }

  it('creates a product for the selected seller with an initial stock', () => {
    return configure(null).then(() => {
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      fixture.detectChanges();
      httpMock.expectOne('/api/admin/sellers?page=0&size=100').flush(sellersPage());
      fixture.detectChanges();

      const sellerSelect = fixture.nativeElement.querySelector('#admin-product-seller') as HTMLSelectElement;
      sellerSelect.value = SELLER_ID;
      sellerSelect.dispatchEvent(new Event('change'));
      setInput(fixture, 'admin-product-sku', 'COFFEE-2');
      setInput(fixture, 'admin-product-name', 'Admin Coffee');
      setInput(fixture, 'admin-product-price', '12.50');
      setInput(fixture, 'admin-product-description', 'Tasty');
      setInput(fixture, 'admin-product-initial', '3');
      fixture.detectChanges();
      clickButton(fixture, 'Создать товар');

      const request = httpMock.expectOne('/api/admin/products');
      expect(request.request.method).toBe('POST');
      expect(request.request.body).toEqual({
        name: 'Admin Coffee',
        description: 'Tasty',
        unitPrice: 12.5,
        currency: 'USD',
        active: true,
        lowStockThreshold: null,
        sku: 'COFFEE-2',
        sellerId: SELLER_ID,
        initialQuantity: 3,
      });
      request.flush(product({ id: 'created-id', sku: 'COFFEE-2' }));
      expect(navigate).toHaveBeenCalledWith(['/admin/products', 'created-id']);
    });
  });

  it('loads an existing product with its stock and updates the stocktake', () => {
    return configure('product-1').then(() => {
      fixture.detectChanges();
      httpMock.expectOne('/api/admin/sellers?page=0&size=100').flush(sellersPage());
      httpMock.expectOne('/api/admin/products/product-1').flush(product());
      httpMock.expectOne('/api/admin/products/product-1/stock').flush(stock());
      fixture.detectChanges();
      httpMock.expectOne('/api/admin/products/product-1/images').flush([]);
      fixture.detectChanges();

      let text = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(text).toContain('Nordic Roast');

      setInput(fixture, 'admin-stock-on-hand', '5');
      setInput(fixture, 'admin-stock-take-reason', 'Инвентаризация');
      fixture.detectChanges();
      clickButton(fixture, 'Установить остаток');

      const request = httpMock.expectOne('/api/admin/products/product-1/stock');
      expect(request.request.method).toBe('PUT');
      expect(request.request.body).toEqual({
        onHand: 5,
        reason: 'Инвентаризация',
        stockVersion: 7,
      });
      request.flush(stock({ onHand: 5, available: 5, stockVersion: 8 }));
      fixture.detectChanges();

      text = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(text).toContain('Остаток обновлён.');
      expect((fixture.nativeElement.querySelector('#admin-stock-on-hand') as HTMLInputElement).value).toBe('5');
    });
  });
});
