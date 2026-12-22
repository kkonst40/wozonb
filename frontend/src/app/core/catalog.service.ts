import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { APP_CONFIG } from './config';
import { compactParams } from './api.utils';
import { Page, Product } from './models/api.models';

export interface CatalogQuery {
  page?: number;
  size?: number;
  active?: boolean;
  sellerId?: string | null;
  q?: string | null;
  sort?: string;
  direction?: 'asc' | 'desc';
}

@Injectable({ providedIn: 'root' })
export class CatalogService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${APP_CONFIG.apiBaseUrl}/products`;

  list(query: CatalogQuery = {}): Observable<Page<Product>> {
    const params = compactParams({
      page: query.page ?? 0,
      size: query.size ?? 20,
      active: query.active,
      sellerId: query.sellerId,
      q: query.q,
      sort: query.sort,
      direction: query.direction,
    });
    return this.http.get<Page<Product>>(this.baseUrl, { params });
  }

  get(productId: string): Observable<Product> {
    return this.http.get<Product>(`${this.baseUrl}/${productId}`);
  }
}
