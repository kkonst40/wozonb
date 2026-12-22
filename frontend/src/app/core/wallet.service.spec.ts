import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { PaymentMethod } from './models/api.models';
import { WalletService } from './wallet.service';

function method(id: string, status: string): PaymentMethod {
  return {
    id,
    brand: 'visa',
    last4: '4242',
    expMonth: 12,
    expYear: 2030,
    status,
    isDefault: status === 'ACTIVE',
    createdAt: '2026-01-01T00:00:00Z',
    revokedAt: status === 'REVOKED' ? '2026-01-02T00:00:00Z' : null,
  };
}

describe('WalletService', () => {
  let service: WalletService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(WalletService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('hides revoked cards from the wallet list', () => {
    let result: PaymentMethod[] | undefined;
    service.list().subscribe((methods) => {
      result = methods;
    });

    const request = httpMock.expectOne('/api/payment-methods');
    expect(request.request.method).toBe('GET');
    request.flush([method('active', 'ACTIVE'), method('revoked', 'REVOKED')]);

    expect(result?.map((item) => item.id)).toEqual(['active']);
  });
});
