import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { APP_CONFIG } from './config';
import { compactParams } from './api.utils';
import {
  AdminProduct,
  AdminProductStock,
  Page,
  SellerOrderDetail,
  SellerOrderSummary,
  SellerRevenue,
} from './models/api.models';

export interface SellerProductQuery {
  page?: number;
  size?: number;
  active?: boolean | null;
  q?: string | null;
  sort?: string | null;
  direction?: 'asc' | 'desc' | null;
}

export interface SellerOrderQuery {
  page?: number;
  size?: number;
  status?: string | null;
}

@Injectable({ providedIn: 'root' })
export class SellerService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${APP_CONFIG.apiBaseUrl}/seller`;

  listProducts(query: SellerProductQuery = {}): Observable<Page<AdminProduct>> {
    return this.http.get<Page<AdminProduct>>(`${this.baseUrl}/products`, {
      params: compactParams({
        page: query.page ?? 0,
        size: query.size ?? 20,
        active: query.active,
        q: query.q,
        sort: query.sort,
        direction: query.direction,
      }),
    });
  }

  getProduct(productId: string): Observable<AdminProduct> {
    return this.http.get<AdminProduct>(`${this.baseUrl}/products/${productId}`);
  }

  createProduct(body: Record<string, unknown>): Observable<AdminProduct> {
    return this.http.post<AdminProduct>(`${this.baseUrl}/products`, body);
  }

  updateProduct(productId: string, body: Record<string, unknown>): Observable<AdminProduct> {
    return this.http.put<AdminProduct>(`${this.baseUrl}/products/${productId}`, body);
  }

  deleteProduct(productId: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/products/${productId}`);
  }

  getStock(productId: string): Observable<AdminProductStock> {
    return this.http.get<AdminProductStock>(`${this.baseUrl}/products/${productId}/stock`);
  }

  setStock(productId: string, body: Record<string, unknown>): Observable<AdminProductStock> {
    return this.http.put<AdminProductStock>(`${this.baseUrl}/products/${productId}/stock`, body);
  }

  adjustStock(
    productId: string,
    body: Record<string, unknown>,
    idempotencyKey: string,
  ): Observable<AdminProductStock> {
    return this.http.post<AdminProductStock>(
      `${this.baseUrl}/products/${productId}/stock/adjustments`,
      body,
      { headers: new HttpHeaders({ 'Idempotency-Key': idempotencyKey }) },
    );
  }

  listOrders(query: SellerOrderQuery = {}): Observable<Page<SellerOrderSummary>> {
    return this.http.get<Page<SellerOrderSummary>>(`${this.baseUrl}/orders`, {
      params: compactParams({
        page: query.page ?? 0,
        size: query.size ?? 20,
        status: query.status,
      }),
    });
  }

  getOrder(orderId: string): Observable<SellerOrderDetail> {
    return this.http.get<SellerOrderDetail>(`${this.baseUrl}/orders/${orderId}`);
  }

  getRevenue(): Observable<SellerRevenue> {
    return this.http.get<SellerRevenue>(`${this.baseUrl}/revenue`);
  }
}
