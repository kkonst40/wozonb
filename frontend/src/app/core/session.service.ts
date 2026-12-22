import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { Observable, of, catchError, finalize, map, shareReplay, tap } from 'rxjs';

import { APP_CONFIG } from './config';
import {
  ChangePasswordRequest,
  Customer,
  CustomerAuthResponse,
  LoginRequest,
  MediaImage,
  RegisterRequest,
  Seller,
  SellerAuthResponse,
  SellerLoginRequest,
} from './models/api.models';

@Injectable({ providedIn: 'root' })
export class SessionService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${APP_CONFIG.apiBaseUrl}`;

  readonly customer = signal<Customer | null>(null);
  readonly customerLoaded = signal(false);
  readonly adminAuthenticated = signal(false);
  readonly adminChecked = signal(false);
  readonly seller = signal<Seller | null>(null);
  readonly sellerLoaded = signal(false);

  private customerAccessToken: string | null = null;
  private sellerAccessToken: string | null = null;
  private customerRequest: Observable<boolean> | null = null;
  private sellerRequest: Observable<boolean> | null = null;
  private customerRefreshRequest: Observable<Customer> | null = null;
  private sellerRefreshRequest: Observable<Seller> | null = null;

  restoreCustomerSession(): Observable<boolean> {
    return this.ensureCustomer();
  }

  accessTokenFor(role: 'customer' | 'seller'): string | null {
    return role === 'seller' ? this.sellerAccessToken : this.customerAccessToken;
  }

  expireCustomer(): void {
    this.clearCustomer();
  }

  expireSeller(): void {
    this.clearSeller();
  }

  updateProfile(request: { email: string; name: string | null }): Observable<Customer> {
    return this.http
      .put<Customer>(`${this.baseUrl}/me`, request)
      .pipe(tap((customer) => this.setCustomer(customer)));
  }

  changePassword(request: ChangePasswordRequest): Observable<void> {
    return this.http.put<void>(`${this.baseUrl}/me/password`, request).pipe(
      tap(() => this.clearCustomer()),
    );
  }

  register(request: RegisterRequest): Observable<Customer> {
    return this.http.post<CustomerAuthResponse>(`${this.baseUrl}/auth/register`, request).pipe(
      map((response) => this.applyCustomerAuth(response)),
    );
  }

  login(request: LoginRequest): Observable<Customer> {
    return this.http.post<CustomerAuthResponse>(`${this.baseUrl}/auth/login`, request).pipe(
      map((response) => this.applyCustomerAuth(response)),
    );
  }

  logout(): Observable<void> {
    return this.http.post<void>(`${this.baseUrl}/auth/logout`, {}).pipe(
      catchError(() => of(undefined)),
      tap(() => this.clearCustomer()),
    );
  }

  refreshCustomerAccess(): Observable<Customer> {
    if (!this.customerRefreshRequest) {
      this.customerRefreshRequest = this.http
        .post<CustomerAuthResponse>(`${this.baseUrl}/auth/refresh`, {})
        .pipe(
          map((response) => this.applyCustomerAuth(response)),
          finalize(() => {
            this.customerRefreshRequest = null;
          }),
          shareReplay({ bufferSize: 1, refCount: false }),
        );
    }
    return this.customerRefreshRequest;
  }

  refreshCustomer(): Observable<Customer | null> {
    return this.http.get<Customer>(`${this.baseUrl}/me`).pipe(
      tap((customer) => this.setCustomer(customer)),
      catchError(() => {
        this.clearCustomer();
        return of(null);
      }),
    );
  }

  ensureCustomer(): Observable<boolean> {
    if (this.customerLoaded()) {
      return of(this.customer() !== null);
    }
    if (!this.customerRequest) {
      this.customerRequest = this.refreshCustomerAccess().pipe(
        map(() => true),
        catchError(() => {
          this.clearCustomer();
          return of(false);
        }),
        finalize(() => {
          this.customerRequest = null;
        }),
        shareReplay({ bufferSize: 1, refCount: false }),
      );
    }
    return this.customerRequest;
  }

  sellerLogin(request: SellerLoginRequest): Observable<Seller> {
    return this.http.post<SellerAuthResponse>(`${this.baseUrl}/seller/auth/login`, request).pipe(
      map((response) => this.applySellerAuth(response)),
    );
  }

  sellerLogout(): Observable<void> {
    return this.http.post<void>(`${this.baseUrl}/seller/auth/logout`, {}).pipe(
      catchError(() => of(undefined)),
      tap(() => this.clearSeller()),
    );
  }

  refreshSellerAccess(): Observable<Seller> {
    if (!this.sellerRefreshRequest) {
      this.sellerRefreshRequest = this.http
        .post<SellerAuthResponse>(`${this.baseUrl}/seller/auth/refresh`, {})
        .pipe(
          map((response) => this.applySellerAuth(response)),
          finalize(() => {
            this.sellerRefreshRequest = null;
          }),
          shareReplay({ bufferSize: 1, refCount: false }),
        );
    }
    return this.sellerRefreshRequest;
  }

  refreshSeller(): Observable<Seller | null> {
    return this.http.get<Seller>(`${this.baseUrl}/seller/me`).pipe(
      tap((seller) => this.setSeller(seller)),
      catchError(() => {
        this.clearSeller();
        return of(null);
      }),
    );
  }

  ensureSeller(): Observable<boolean> {
    if (this.sellerLoaded()) {
      return of(this.seller() !== null);
    }
    if (!this.sellerRequest) {
      this.sellerRequest = this.refreshSellerAccess().pipe(
        map(() => true),
        catchError(() => {
          this.clearSeller();
          return of(false);
        }),
        finalize(() => {
          this.sellerRequest = null;
        }),
        shareReplay({ bufferSize: 1, refCount: false }),
      );
    }
    return this.sellerRequest;
  }

  updateSellerProfile(request: { name: string; email: string }): Observable<Seller> {
    return this.http
      .put<Seller>(`${this.baseUrl}/seller/me`, request)
      .pipe(tap((seller) => this.setSeller(seller)));
  }

  applyCustomerAvatar(image: MediaImage | null): void {
    const current = this.customer();
    if (current) {
      this.setCustomer({ ...current, avatar: image });
    }
  }

  applySellerLogo(logo: MediaImage | null): void {
    const current = this.seller();
    if (current) {
      this.setSeller({ ...current, logo });
    }
  }

  sellerChangePassword(request: ChangePasswordRequest): Observable<void> {
    return this.http.put<void>(`${this.baseUrl}/seller/me/password`, request).pipe(
      tap(() => this.clearSeller()),
    );
  }

  adminLogin(token: string): Observable<void> {
    return this.http.post<void>(`${this.baseUrl}/admin/auth/login`, { token }).pipe(
      tap(() => {
        this.adminAuthenticated.set(true);
        this.adminChecked.set(true);
      }),
    );
  }

  adminLogout(): Observable<void> {
    return this.http.post<void>(`${this.baseUrl}/admin/auth/logout`, {}).pipe(
      tap(() => {
        this.adminAuthenticated.set(false);
        this.adminChecked.set(true);
      }),
    );
  }

  ensureAdmin(): Observable<boolean> {
    if (this.adminChecked()) {
      return of(this.adminAuthenticated());
    }
    return this.http.get<{ authenticated: boolean }>(`${this.baseUrl}/admin/auth/session`).pipe(
      map((response) => {
        this.adminAuthenticated.set(response.authenticated === true);
        this.adminChecked.set(true);
        return response.authenticated === true;
      }),
      catchError(() => {
        this.adminAuthenticated.set(false);
        this.adminChecked.set(true);
        return of(false);
      }),
    );
  }

  private applyCustomerAuth(response: CustomerAuthResponse): Customer {
    this.customerAccessToken = response.accessToken;
    this.setCustomer(response.customer);
    return response.customer;
  }

  private applySellerAuth(response: SellerAuthResponse): Seller {
    this.sellerAccessToken = response.accessToken;
    this.setSeller(response.seller);
    return response.seller;
  }

  private setCustomer(customer: Customer): void {
    this.customer.set(customer);
    this.customerLoaded.set(true);
  }

  private clearCustomer(): void {
    this.customerAccessToken = null;
    this.customer.set(null);
    this.customerLoaded.set(true);
  }

  private setSeller(seller: Seller): void {
    this.seller.set(seller);
    this.sellerLoaded.set(true);
  }

  private clearSeller(): void {
    this.sellerAccessToken = null;
    this.seller.set(null);
    this.sellerLoaded.set(true);
  }
}
