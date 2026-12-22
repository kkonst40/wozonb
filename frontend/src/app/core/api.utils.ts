import { HttpErrorResponse, HttpParams } from '@angular/common/http';

export interface ApiErrorInfo {
  status: number;
  code: string | null;
  message: string;
}

export function newIdempotencyKey(prefix: string): string {
  const cryptoObject = globalThis.crypto as Crypto | undefined;
  const suffix =
    cryptoObject && typeof cryptoObject.randomUUID === 'function'
      ? cryptoObject.randomUUID()
      : `${Date.now().toString(36)}-${Math.random().toString(16).slice(2)}`;
  return `${prefix}-${suffix}`;
}

export function compactParams(
  values: Record<string, string | number | boolean | null | undefined>,
): HttpParams {
  let params = new HttpParams();
  for (const [key, value] of Object.entries(values)) {
    if (value === null || value === undefined || value === '') {
      continue;
    }
    params = params.set(key, String(value));
  }
  return params;
}

export function toApiErrorInfo(error: unknown): ApiErrorInfo {
  if (error instanceof HttpErrorResponse) {
    const body: unknown = error.error;
    let code: string | null = null;
    let message = '';
    if (body && typeof body === 'object') {
      const record = body as Record<string, unknown>;
      if (typeof record['code'] === 'string') {
        code = record['code'];
      }
      if (typeof record['detail'] === 'string') {
        message = record['detail'];
      } else if (typeof record['message'] === 'string') {
        message = record['message'];
      }
    } else if (typeof body === 'string' && body.trim()) {
      message = body.trim();
    }
    if (error.status === 0) {
      code = code ?? 'network_error';
      message = message || 'Не удалось подключиться. Попробуйте позже.';
    }
    if (!message) {
      message = `Ошибка запроса (${error.status})`;
    }
    return { status: error.status, code, message };
  }
  if (error instanceof Error) {
    return { status: 0, code: null, message: error.message };
  }
  return { status: 0, code: null, message: 'Неизвестная ошибка' };
}

export function errorMessage(error: unknown): string {
  return toApiErrorInfo(error).message;
}

export function formatMoney(amount: number | null | undefined, currency: string | null | undefined): string {
  const value = amount ?? 0;
  const code = currency || 'USD';
  try {
    return new Intl.NumberFormat('ru-RU', {
      style: 'currency',
      currency: code,
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    }).format(value);
  } catch {
    return `${value.toFixed(2)} ${code}`;
  }
}

export function formatDateTime(value: string | null | undefined): string {
  if (!value) {
    return '—';
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return value;
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
}

export function formatCardBrand(brand: string | null | undefined): string {
  if (!brand) {
    return 'Карта';
  }
  return brand.charAt(0).toUpperCase() + brand.slice(1);
}

export function formatExpiry(month: number, year: number): string {
  return `${String(month).padStart(2, '0')}/${String(year).slice(-2)}`;
}
