import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

import { APP_CONFIG } from './config';
import { compactParams } from './api.utils';
import {
  CreateOrderRequest,
  Order,
  OrderDetail,
  OrderSummary,
  Page,
} from './models/api.models';

export interface OrderListQuery {
  page?: number;
  size?: number;
  status?: string | null;
}

export interface CreateOrderResult {
  order: Order;
  /** `201` — заказ создан впервые; `200` — идемпотентный повтор. */
  created: boolean;
}

@Injectable({ providedIn: 'root' })
export class OrdersService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${APP_CONFIG.apiBaseUrl}/orders`;

  create(request: CreateOrderRequest, idempotencyKey: string): Observable<CreateOrderResult> {
    return this.http
      .post<Order>(this.baseUrl, request, {
        headers: new HttpHeaders({ 'Idempotency-Key': idempotencyKey }),
        observe: 'response',
      })
      .pipe(
        map((response) => {
          if (!response.body) {
            throw new Error('Пустой ответ при создании заказа');
          }
          return {
            order: response.body,
            created: response.status === 201,
          };
        }),
      );
  }

  list(query: OrderListQuery = {}): Observable<Page<OrderSummary>> {
    const params = compactParams({
      page: query.page ?? 0,
      size: query.size ?? 20,
      status: query.status,
    });
    return this.http.get<Page<OrderSummary>>(this.baseUrl, { params });
  }

  get(orderId: string): Observable<OrderDetail> {
    return this.http.get<OrderDetail>(`${this.baseUrl}/${orderId}`);
  }
}
