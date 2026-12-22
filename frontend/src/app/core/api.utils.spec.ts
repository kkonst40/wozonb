import { HttpErrorResponse } from '@angular/common/http';

import {
  compactParams,
  formatCardBrand,
  formatExpiry,
  formatMoney,
  newIdempotencyKey,
  toApiErrorInfo,
} from './api.utils';

describe('api.utils', () => {
  it('builds prefixed idempotency keys', () => {
    const key = newIdempotencyKey('order');
    expect(key.startsWith('order-')).toBe(true);
    expect(key.length).toBeGreaterThan(10);
    expect(newIdempotencyKey('order')).not.toBe(key);
  });

  it('skips empty values in query params', () => {
    const params = compactParams({
      page: 1,
      q: null,
      status: '',
      unread: true,
    });
    expect(params.get('page')).toBe('1');
    expect(params.has('q')).toBe(false);
    expect(params.has('status')).toBe(false);
    expect(params.get('unread')).toBe('true');
  });

  it('maps ProblemDetail and network errors', () => {
    const problem = new HttpErrorResponse({
      status: 409,
      error: { code: 'duplicate_email', detail: 'Email already exists' },
    });
    expect(toApiErrorInfo(problem)).toEqual({
      status: 409,
      code: 'duplicate_email',
      message: 'Email already exists',
    });

    const network = new HttpErrorResponse({ status: 0, error: new ProgressEvent('error') });
    expect(toApiErrorInfo(network).code).toBe('network_error');
    expect(toApiErrorInfo(network).status).toBe(0);
  });

  it('formats money, card brand and expiry', () => {
    expect(formatMoney(42.5, 'USD')).toContain('42,50');
    expect(formatCardBrand('visa')).toBe('Visa');
    expect(formatCardBrand(null)).toBe('Карта');
    expect(formatExpiry(3, 2030)).toBe('03/30');
  });
});
