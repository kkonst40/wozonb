import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { EMPTY, Observable, expand, reduce } from 'rxjs';

import { APP_CONFIG } from './config';
import { compactParams } from './api.utils';
import {
  AdminNotification,
  AdminOrderDetail,
  AdminPayment,
  AdminProduct,
  AdminProductStock,
  Customer,
  ManualReconciliationQueueItem,
  ManualReconciliationResult,
  OrderSummary,
  Page,
  PaymentConflict,
  ResolvePaymentConflictRequest,
  Seller,
} from './models/api.models';

export interface PaymentConflictListQuery {
  resolved?: boolean;
  reason?: string | null;
  page?: number;
  size?: number;
}

export interface AdminListQuery {
  page?: number;
  size?: number;
  customerId?: string | null;
  status?: string | null;
  q?: string | null;
  active?: boolean;
  sellerId?: string | null;
  sort?: string;
  direction?: 'asc' | 'desc';
}

@Injectable({ providedIn: 'root' })
export class AdminService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${APP_CONFIG.apiBaseUrl}/admin`;

  listCustomers(query: { page?: number; size?: number } = {}): Observable<Page<Customer>> {
    return this.http.get<Page<Customer>>(`${this.baseUrl}/customers`, {
      params: compactParams({ page: query.page ?? 0, size: query.size ?? 20 }),
    });
  }

  listAllCustomers(): Observable<Customer[]> {
    return this.collectPages((page, size) => this.listCustomers({ page, size }));
  }

  createCustomer(body: Record<string, unknown>): Observable<Customer> {
    return this.http.post<Customer>(`${this.baseUrl}/customers`, body);
  }

  updateCustomer(customerId: string, body: Record<string, unknown>): Observable<Customer> {
    return this.http.put<Customer>(`${this.baseUrl}/customers/${customerId}`, body);
  }

  private collectPages<T>(
    fetch: (page: number, size: number) => Observable<Page<T>>,
  ): Observable<T[]> {
    return fetch(0, 100).pipe(
      expand((response) =>
        response.page + 1 < response.totalPages
          ? fetch(response.page + 1, response.size)
          : EMPTY,
      ),
      reduce((items, response) => items.concat(response.items), [] as T[]),
    );
  }

  listSellers(query: { page?: number; size?: number } = {}): Observable<Page<Seller>> {
    return this.http.get<Page<Seller>>(`${this.baseUrl}/sellers`, {
      params: compactParams({ page: query.page ?? 0, size: query.size ?? 20 }),
    });
  }

  listAllSellers(): Observable<Seller[]> {
    return this.collectPages((page, size) => this.listSellers({ page, size }));
  }

  getSeller(sellerId: string): Observable<Seller> {
    return this.http.get<Seller>(`${this.baseUrl}/sellers/${sellerId}`);
  }

  createSeller(body: Record<string, unknown>): Observable<Seller> {
    return this.http.post<Seller>(`${this.baseUrl}/sellers`, body);
  }

  updateSeller(sellerId: string, body: Record<string, unknown>): Observable<Seller> {
    return this.http.put<Seller>(`${this.baseUrl}/sellers/${sellerId}`, body);
  }

  listProducts(query: AdminListQuery = {}): Observable<Page<AdminProduct>> {
    return this.http.get<Page<AdminProduct>>(`${this.baseUrl}/products`, {
      params: compactParams({
        page: query.page ?? 0,
        size: query.size ?? 20,
        active: query.active,
        sellerId: query.sellerId,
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

  listPaymentConflicts(query: PaymentConflictListQuery = {}): Observable<Page<PaymentConflict>> {
    return this.http.get<Page<PaymentConflict>>(`${this.baseUrl}/payment-conflicts`, {
      params: compactParams({
        resolved: query.resolved ?? false,
        reason: query.reason,
        page: query.page ?? 0,
        size: query.size ?? 20,
      }),
    });
  }

  resolvePaymentConflict(
    conflictId: string,
    body: ResolvePaymentConflictRequest,
  ): Observable<PaymentConflict> {
    return this.http.post<PaymentConflict>(
      `${this.baseUrl}/payment-conflicts/${conflictId}/resolve`,
      body,
    );
  }

  listOrders(query: AdminListQuery = {}): Observable<Page<OrderSummary>> {
    return this.http.get<Page<OrderSummary>>(`${this.baseUrl}/orders`, {
      params: compactParams({
        page: query.page ?? 0,
        size: query.size ?? 20,
        customerId: query.customerId,
        status: query.status,
      }),
    });
  }

  getOrder(orderId: string): Observable<AdminOrderDetail> {
    return this.http.get<AdminOrderDetail>(`${this.baseUrl}/orders/${orderId}`);
  }

  listPayments(query: AdminListQuery = {}): Observable<Page<AdminPayment>> {
    return this.http.get<Page<AdminPayment>>(`${this.baseUrl}/payments`, {
      params: compactParams({
        page: query.page ?? 0,
        size: query.size ?? 20,
        customerId: query.customerId,
        status: query.status,
      }),
    });
  }

  manualQueue(limit = 50): Observable<ManualReconciliationQueueItem[]> {
    return this.http.get<ManualReconciliationQueueItem[]>(
      `${this.baseUrl}/payments/manual-reconciliation`,
      { params: compactParams({ limit }) },
    );
  }

  reconcile(
    paymentId: string,
    body: Record<string, unknown>,
  ): Observable<ManualReconciliationResult> {
    return this.http.post<ManualReconciliationResult>(
      `${this.baseUrl}/payments/${paymentId}/manual-reconciliation`,
      body,
    );
  }

  listNotifications(query: AdminListQuery & { orderId?: string | null; type?: string | null; unread?: boolean } = {}): Observable<Page<AdminNotification>> {
    return this.http.get<Page<AdminNotification>>(`${this.baseUrl}/notifications`, {
      params: compactParams({
        page: query.page ?? 0,
        size: query.size ?? 20,
        customerId: query.customerId,
        orderId: query.orderId,
        type: query.type,
        status: query.status,
        unread: query.unread,
      }),
    });
  }

  getNotification(notificationId: string): Observable<AdminNotification> {
    return this.http.get<AdminNotification>(`${this.baseUrl}/notifications/${notificationId}`);
  }
}
