import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

import { APP_CONFIG } from './config';
import { PaymentMethod } from './models/api.models';

@Injectable({ providedIn: 'root' })
export class WalletService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${APP_CONFIG.apiBaseUrl}/payment-methods`;

  list(): Observable<PaymentMethod[]> {
    return this.http
      .get<PaymentMethod[]>(this.baseUrl)
      .pipe(map((methods) => methods.filter((method) => method.status !== 'REVOKED')));
  }

  get(paymentMethodId: string): Observable<PaymentMethod> {
    return this.http.get<PaymentMethod>(`${this.baseUrl}/${paymentMethodId}`);
  }

  bind(providerPaymentMethodId: string, idempotencyKey: string): Observable<PaymentMethod> {
    return this.http.post<PaymentMethod>(
      this.baseUrl,
      { providerPaymentMethodId },
      { headers: new HttpHeaders({ 'Idempotency-Key': idempotencyKey }) },
    );
  }

  setDefault(paymentMethodId: string): Observable<PaymentMethod> {
    return this.http.post<PaymentMethod>(`${this.baseUrl}/${paymentMethodId}/default`, {});
  }

  revoke(paymentMethodId: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/${paymentMethodId}`);
  }
}
