import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';

import { Product } from '../../core/models/api.models';
import { ProductDetailPage } from './product-detail-page';

const product: Product = {
  id: 'product-1',
  sku: 'SKU-1',
  sellerId: 'seller-1',
  name: 'Test Product',
  description: null,
  unitPrice: 10,
  currency: 'USD',
  active: true,
  availableQuantity: 5,
  lowStock: false,
};

describe('ProductDetailPage', () => {
  let fixture: ComponentFixture<ProductDetailPage>;
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    localStorage.clear();
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ProductDetailPage],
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
    fixture = TestBed.createComponent(ProductDetailPage);
    fixture.detectChanges();
    httpMock.expectOne('/api/products/product-1').flush(product);
    fixture.detectChanges();
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('normalizes an invalid quantity on blur so the input matches the added amount', () => {
    const input = fixture.nativeElement.querySelector('#quantity') as HTMLInputElement;
    input.value = '0';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(input.value).toBe('0');

    input.dispatchEvent(new Event('blur'));
    fixture.detectChanges();
    expect(input.value).toBe('1');

    input.value = '1200';
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    fixture.detectChanges();
    expect(input.value).toBe('999');
  });
});
