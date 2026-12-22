import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { APP_CONFIG } from './config';
import { MediaImage } from './models/api.models';

@Injectable({ providedIn: 'root' })
export class MediaService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = APP_CONFIG.apiBaseUrl;

  listBanners(): Observable<MediaImage[]> {
    return this.http.get<MediaImage[]>(`${this.baseUrl}/banners`);
  }

  listAdminBanners(): Observable<MediaImage[]> {
    return this.http.get<MediaImage[]>(`${this.baseUrl}/admin/banners`);
  }

  uploadBanner(file: File): Observable<MediaImage> {
    return this.upload(`${this.baseUrl}/admin/banners`, file);
  }

  reorderBanners(mediaIds: string[]): Observable<MediaImage[]> {
    return this.http.put<MediaImage[]>(`${this.baseUrl}/admin/banners/order`, { mediaIds });
  }

  deleteBanner(mediaId: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/admin/banners/${mediaId}`);
  }

  listSellerProductImages(productId: string): Observable<MediaImage[]> {
    return this.http.get<MediaImage[]>(`${this.baseUrl}/seller/products/${productId}/images`);
  }

  uploadSellerProductImage(productId: string, file: File): Observable<MediaImage> {
    return this.upload(`${this.baseUrl}/seller/products/${productId}/images`, file);
  }

  reorderSellerProductImages(productId: string, mediaIds: string[]): Observable<MediaImage[]> {
    return this.http.put<MediaImage[]>(`${this.baseUrl}/seller/products/${productId}/images/order`, {
      mediaIds,
    });
  }

  deleteSellerProductImage(productId: string, mediaId: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/seller/products/${productId}/images/${mediaId}`);
  }

  listAdminProductImages(productId: string): Observable<MediaImage[]> {
    return this.http.get<MediaImage[]>(`${this.baseUrl}/admin/products/${productId}/images`);
  }

  uploadAdminProductImage(productId: string, file: File): Observable<MediaImage> {
    return this.upload(`${this.baseUrl}/admin/products/${productId}/images`, file);
  }

  reorderAdminProductImages(productId: string, mediaIds: string[]): Observable<MediaImage[]> {
    return this.http.put<MediaImage[]>(`${this.baseUrl}/admin/products/${productId}/images/order`, {
      mediaIds,
    });
  }

  deleteAdminProductImage(productId: string, mediaId: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/admin/products/${productId}/images/${mediaId}`);
  }

  uploadCustomerAvatar(file: File): Observable<MediaImage> {
    return this.upload(`${this.baseUrl}/me/avatar`, file);
  }

  deleteCustomerAvatar(): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/me/avatar`);
  }

  uploadSellerLogo(file: File): Observable<MediaImage> {
    return this.upload(`${this.baseUrl}/seller/me/logo`, file);
  }

  deleteSellerLogo(): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/seller/me/logo`);
  }

  uploadAdminCustomerAvatar(customerId: string, file: File): Observable<MediaImage> {
    return this.upload(`${this.baseUrl}/admin/customers/${customerId}/avatar`, file);
  }

  deleteAdminCustomerAvatar(customerId: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/admin/customers/${customerId}/avatar`);
  }

  uploadAdminSellerLogo(sellerId: string, file: File): Observable<MediaImage> {
    return this.upload(`${this.baseUrl}/admin/sellers/${sellerId}/logo`, file);
  }

  deleteAdminSellerLogo(sellerId: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/admin/sellers/${sellerId}/logo`);
  }

  private upload(url: string, file: File): Observable<MediaImage> {
    const form = new FormData();
    form.append('file', file);
    return this.http.post<MediaImage>(url, form);
  }
}
