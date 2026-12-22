import { HttpClient } from '@angular/common/http';
import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { Observable, catchError, finalize, of, switchMap, tap, throwError } from 'rxjs';

import { errorMessage, toApiErrorInfo } from './api.utils';
import { APP_CONFIG } from './config';
import {
  AddCartItemRequest,
  Cart,
  CartItem,
  MediaImage,
  MergeCartRequest,
  Product,
  SetCartItemRequest,
} from './models/api.models';
import { primaryImage } from './media.utils';
import { SessionService } from './session.service';

export interface CartLine {
  productId: string;
  quantity: number;
  sku: string;
  name: string;
  unitPrice: number | null;
  currency: string;
  available: boolean;
  unavailableReason: string | null;
  lineTotal: number | null;
  availableQuantity: number | null;
  image: MediaImage | null;
}

interface StoredCartLine {
  productId: string;
  quantity: number;
}

interface ProductLookupResponse {
  items: Product[];
}

const STORAGE_KEY = 'order-demo-cart-v1';
const MAX_QUANTITY = 999;
const MAX_LINES = 100;
const EMPTY_CART: Cart = {
  items: [],
  totalQuantity: 0,
  totalAmount: 0,
  currency: null,
  updatedAt: null,
};

@Injectable({ providedIn: 'root' })
export class CartService {
  private readonly http = inject(HttpClient);
  private readonly session = inject(SessionService);
  private readonly baseUrl = `${APP_CONFIG.apiBaseUrl}/cart`;

  private readonly localLines = signal<StoredCartLine[]>(this.readFromStorage());
  private readonly guestProducts = signal<Record<string, Product | null>>({});
  private readonly serverCart = signal<Cart | null>(null);
  private readonly loadingState = signal(false);
  private readonly pendingRequests = signal(0);
  private readonly errorState = signal<string | null>(null);

  private activeCustomerId: string | null = null;
  private sessionInitialized = false;
  private generation = 0;
  private requestVersion = 0;
  private appliedVersion = 0;

  private readonly serverMode = computed(() => this.session.customer() !== null);

  readonly loading = this.loadingState.asReadonly();
  readonly busy = computed(() => this.pendingRequests() > 0);
  readonly error = this.errorState.asReadonly();

  readonly items = computed<CartLine[]>(() => {
    if (this.serverMode()) {
      const cart = this.serverCart();
      const currency = cart?.currency ?? 'USD';
      return (cart?.items ?? []).map((item) => this.fromServerItem(item, currency));
    }
    const products = this.guestProducts();
    const lines = this.localLines().map((line) => this.fromLocalLine(line, products[line.productId]));
    const cartCurrency = lines.find((line) => line.unitPrice !== null)?.currency ?? null;
    if (!cartCurrency) {
      return lines;
    }
    return lines.map((line) =>
      line.unitPrice !== null && line.currency !== cartCurrency
        ? {
            ...line,
            available: false,
            unavailableReason: 'currency_conflict',
            lineTotal: null,
          }
        : line,
    );
  });

  readonly totalQuantity = computed(() => {
    if (this.serverMode()) {
      return this.serverCart()?.totalQuantity ?? 0;
    }
    return this.localLines().reduce((sum, line) => sum + line.quantity, 0);
  });

  readonly totalAmount = computed(() => {
    if (this.serverMode()) {
      return this.serverCart()?.totalAmount ?? 0;
    }
    return this.items().reduce((sum, line) => sum + (line.lineTotal ?? 0), 0);
  });

  readonly currency = computed(() => {
    if (this.serverMode()) {
      return this.serverCart()?.currency ?? 'USD';
    }
    return this.items().find((line) => line.unitPrice !== null)?.currency ?? 'USD';
  });

  readonly isEmpty = computed(() => this.items().length === 0);
  readonly hasAvailableItems = computed(() => this.items().some((line) => line.available));
  readonly hasUnavailableItems = computed(() => this.items().some((line) => !line.available));

  constructor() {
    effect(() => {
      this.session.customer();
      untracked(() => this.syncSession());
    });
  }

  /**
   * Switches the active cart when the session customer changes. Signed-in
   * customers get the server cart (merging leftover local lines idempotently);
   * guests keep the localStorage cart.
   */
  syncSession(): void {
    const customerId = this.session.customer()?.customerId ?? null;
    if (this.sessionInitialized && customerId === this.activeCustomerId) {
      return;
    }
    this.sessionInitialized = true;
    this.activeCustomerId = customerId;
    this.generation++;
    this.requestVersion = 0;
    this.appliedVersion = 0;
    this.errorState.set(null);
    this.serverCart.set(null);
    if (!customerId) {
      this.loadingState.set(false);
      if (this.localLines().length > 0) {
        this.refreshGuestProducts();
      } else {
        this.guestProducts.set({});
      }
      return;
    }
    this.guestProducts.set({});
    this.loadFromServer();
  }

  reload(): void {
    const customerId = this.session.customer()?.customerId ?? null;
    this.sessionInitialized = true;
    if (!customerId) {
      this.activeCustomerId = null;
      this.generation++;
      this.requestVersion = 0;
      this.appliedVersion = 0;
      this.errorState.set(null);
      this.refreshGuestProducts();
      return;
    }
    this.activeCustomerId = customerId;
    this.generation++;
    this.requestVersion = 0;
    this.appliedVersion = 0;
    this.errorState.set(null);
    this.loadFromServer();
  }

  private refreshGuestProducts(): void {
    const lines = this.localLines();
    if (lines.length === 0) {
      this.guestProducts.set({});
      this.loadingState.set(false);
      return;
    }
    const productIds = [...new Set(lines.map((line) => line.productId))];
    const gen = this.generation;
    const version = ++this.requestVersion;
    this.loadingState.set(true);
    this.errorState.set(null);
    this.http
      .post<ProductLookupResponse>(`${APP_CONFIG.apiBaseUrl}/products/lookup`, { productIds })
      .pipe(
        finalize(() => {
          if (gen === this.generation && version === this.requestVersion) {
            this.loadingState.set(false);
          }
        }),
      )
      .subscribe({
        next: (response) => {
          if (gen !== this.generation || version !== this.requestVersion) {
            return;
          }
          const byId = new Map((response.items ?? []).map((product) => [product.id, product]));
          this.guestProducts.update((existing) => {
            const next = { ...existing };
            for (const id of productIds) {
              next[id] = byId.get(id) ?? null;
            }
            return next;
          });
        },
        error: (exception: unknown) => {
          if (gen !== this.generation) {
            return;
          }
          this.errorState.set(errorMessage(exception));
        },
      });
  }

  dismissError(): void {
    this.errorState.set(null);
  }

  add(product: Product, quantity = 1): void {
    this.syncSession();
    const normalized = Number.isFinite(quantity) ? Math.trunc(quantity) : 1;
    const safeQuantity = Math.min(MAX_QUANTITY, Math.max(1, normalized));
    if (!this.serverMode()) {
      this.addLocal(product, safeQuantity);
      return;
    }
    this.errorState.set(null);
    const body: AddCartItemRequest = { productId: product.id, quantity: safeQuantity };
    this.mutate(this.http.post<Cart>(`${this.baseUrl}/items`, body));
  }

  setQuantity(productId: string, quantity: number): void {
    this.syncSession();
    const normalized = Number.isFinite(quantity) ? Math.trunc(quantity) : 0;
    if (!this.serverMode()) {
      this.setLocalQuantity(productId, normalized);
      return;
    }
    if (normalized <= 0) {
      this.remove(productId);
      return;
    }
    this.errorState.set(null);
    const body: SetCartItemRequest = {
      quantity: Math.min(MAX_QUANTITY, normalized),
    };
    this.mutate(
      this.http.put<Cart>(`${this.baseUrl}/items/${encodeURIComponent(productId)}`, body),
    );
  }

  remove(productId: string): void {
    this.syncSession();
    if (!this.serverMode()) {
      this.removeLocal(productId);
      return;
    }
    this.errorState.set(null);
    this.mutate(
      this.http.delete<Cart>(`${this.baseUrl}/items/${encodeURIComponent(productId)}`),
    );
  }

  clear(): void {
    this.syncSession();
    if (!this.serverMode()) {
      this.clearLocal();
      return;
    }
    this.errorState.set(null);
    this.mutate(this.http.delete<Cart>(this.baseUrl));
  }

  resetAfterOrder(): void {
    this.errorState.set(null);
    if (this.serverMode()) {
      // BFF clears the server cart best-effort only after a new order (`201`).
      this.appliedVersion = ++this.requestVersion;
      this.serverCart.set({ ...EMPTY_CART, items: [] });
      return;
    }
    this.clearLocal();
  }

  private loadFromServer(): void {
    const gen = this.generation;
    const version = ++this.requestVersion;
    this.loadingState.set(true);
    const localSnapshot = this.localLines();
    const request$ =
      localSnapshot.length > 0
        ? this.mergeThenGet(localSnapshot, gen)
        : this.http.get<Cart>(this.baseUrl);
    request$
      .pipe(
        finalize(() => {
          if (gen === this.generation) {
            this.loadingState.set(false);
          }
        }),
      )
      .subscribe({
        next: (cart) => {
          if (gen !== this.generation || version < this.appliedVersion) {
            return;
          }
          this.appliedVersion = version;
          this.serverCart.set(cart);
        },
        error: (exception: unknown) => {
          if (gen !== this.generation) {
            return;
          }
          this.errorState.set(errorMessage(exception));
        },
      });
  }

  private mergeThenGet(localSnapshot: StoredCartLine[], gen: number): Observable<Cart> {
    const productIds = localSnapshot.map((line) => line.productId);
    const skippedMessage =
      'Недоступные товары или товары в другой валюте не перенесены из локальной корзины.';
    return this.http
      .post<ProductLookupResponse>(`${APP_CONFIG.apiBaseUrl}/products/lookup`, { productIds })
      .pipe(
        catchError(() => of(null)),
        switchMap((lookup) => {
          let lines = localSnapshot;
          let skipped = 0;
          if (lookup) {
            const byId = new Map((lookup.items ?? []).map((product) => [product.id, product]));
            let currency: string | null = null;
            lines = [];
            for (const line of localSnapshot) {
              const product = byId.get(line.productId);
              if (!product || !product.active) {
                skipped++;
                continue;
              }
              if (currency === null) {
                currency = product.currency;
              } else if (currency !== product.currency) {
                skipped++;
                continue;
              }
              lines.push(line);
            }
          }
          if (lines.length === 0) {
            if (gen === this.generation) {
              this.clearLocal();
              if (skipped > 0) {
                this.errorState.set(skippedMessage);
              }
            }
            return this.http.get<Cart>(this.baseUrl);
          }
          const request: MergeCartRequest = {
            items: lines.map((line) => ({
              productId: line.productId,
              quantity: line.quantity,
            })),
          };
          return this.http.post<Cart>(`${this.baseUrl}/merge`, request).pipe(
            tap(() => {
              if (gen === this.generation) {
                this.clearLocal();
                if (skipped > 0) {
                  this.errorState.set(skippedMessage);
                }
              }
            }),
            catchError((exception: unknown) => {
              if (gen === this.generation) {
                const info = toApiErrorInfo(exception);
                if ([400, 404, 409, 422].includes(info.status)) {
                  this.clearLocal();
                  this.errorState.set(`Не удалось объединить локальную корзину: ${info.message}`);
                } else {
                  this.errorState.set(info.message);
                }
              }
              return this.http.get<Cart>(this.baseUrl).pipe(
                catchError(() => throwError(() => exception)),
              );
            }),
          );
        }),
      );
  }

  private mutate(request$: Observable<Cart>): void {
    const gen = this.generation;
    const version = ++this.requestVersion;
    this.pendingRequests.update((count) => count + 1);
    request$
      .pipe(
        finalize(() => {
          this.pendingRequests.update((count) => Math.max(0, count - 1));
        }),
      )
      .subscribe({
        next: (cart) => {
          if (gen !== this.generation || version < this.appliedVersion) {
            return;
          }
          this.appliedVersion = version;
          this.serverCart.set(cart);
        },
        error: (exception: unknown) => {
          if (gen !== this.generation) {
            return;
          }
          this.errorState.set(errorMessage(exception));
        },
      });
  }

  private fromServerItem(item: CartItem, fallbackCurrency: string): CartLine {
    const product = item.product;
    return {
      productId: item.productId,
      quantity: item.quantity,
      sku: product?.sku ?? '—',
      name: product?.name ?? 'Товар недоступен',
      unitPrice: product?.unitPrice ?? null,
      currency: product?.currency ?? fallbackCurrency,
      available: item.available,
      unavailableReason: item.unavailableReason,
      lineTotal: item.lineTotal,
      availableQuantity: product?.availableQuantity ?? null,
      image: primaryImage(product?.images),
    };
  }

  private fromLocalLine(line: StoredCartLine, product: Product | null | undefined): CartLine {
    if (!product) {
      return {
        productId: line.productId,
        quantity: line.quantity,
        sku: '—',
        name: 'Товар недоступен',
        unitPrice: null,
        currency: 'USD',
        available: false,
        unavailableReason: 'product_not_found',
        lineTotal: null,
        availableQuantity: null,
        image: null,
      };
    }
    let unavailableReason: string | null = null;
    if (!product.active) {
      unavailableReason = 'product_inactive';
    } else if (product.availableQuantity <= 0) {
      unavailableReason = 'out_of_stock';
    } else if (product.availableQuantity < line.quantity) {
      unavailableReason = 'insufficient_stock';
    }
    const available = unavailableReason === null;
    return {
      productId: line.productId,
      quantity: line.quantity,
      sku: product.sku,
      name: product.name,
      unitPrice: product.unitPrice,
      currency: product.currency,
      available,
      unavailableReason,
      lineTotal: available
        ? Math.round(product.unitPrice * line.quantity * 100) / 100
        : null,
      availableQuantity: product.availableQuantity,
      image: primaryImage(product.images),
    };
  }

  private addLocal(product: Product, quantity: number): void {
    this.errorState.set(null);
    if (!product.active) {
      this.errorState.set('Товар снят с продажи и не может быть добавлен в корзину.');
      return;
    }
    const existingCurrencies = new Set<string>();
    for (const line of this.localLines()) {
      const known = this.guestProducts()[line.productId];
      if (known) {
        existingCurrencies.add(known.currency);
      }
    }
    if (
      existingCurrencies.size > 0 &&
      (existingCurrencies.size > 1 || !existingCurrencies.has(product.currency))
    ) {
      const [cartCurrency] = existingCurrencies;
      this.errorState.set(
        `Все товары в корзине должны быть в одной валюте (${cartCurrency})`,
      );
      return;
    }
    this.guestProducts.update((products) => ({ ...products, [product.id]: product }));
    const lines = this.localLines();
    const existing = lines.find((line) => line.productId === product.id);
    if (existing) {
      this.setLocalLines(
        lines.map((line) =>
          line.productId === product.id
            ? {
                productId: line.productId,
                quantity: Math.min(MAX_QUANTITY, line.quantity + quantity),
              }
            : line,
        ),
      );
      return;
    }
    if (lines.length >= MAX_LINES) {
      this.errorState.set(`В корзине может быть не более ${MAX_LINES} товаров`);
      return;
    }
    this.setLocalLines([...lines, { productId: product.id, quantity }]);
  }

  private setLocalQuantity(productId: string, quantity: number): void {
    this.errorState.set(null);
    if (quantity <= 0) {
      this.removeLocal(productId);
      return;
    }
    this.setLocalLines(
      this.localLines().map((line) =>
        line.productId === productId
          ? { ...line, quantity: Math.min(MAX_QUANTITY, quantity) }
          : line,
      ),
    );
  }

  private removeLocal(productId: string): void {
    this.setLocalLines(this.localLines().filter((line) => line.productId !== productId));
    this.guestProducts.update((products) => {
      const next = { ...products };
      delete next[productId];
      return next;
    });
  }

  private clearLocal(): void {
    this.setLocalLines([]);
    this.guestProducts.set({});
  }

  private setLocalLines(lines: StoredCartLine[]): void {
    this.localLines.set(lines);
    this.persist(lines);
  }

  private persist(lines: StoredCartLine[]): void {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(lines));
    } catch {
      // Storage can be unavailable in private mode; the in-memory cart still works.
    }
  }

  private readFromStorage(): StoredCartLine[] {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (!raw) {
        return [];
      }
      const parsed: unknown = JSON.parse(raw);
      if (!Array.isArray(parsed)) {
        return [];
      }
      const byId = new Map<string, number>();
      for (const value of parsed) {
        if (byId.size >= MAX_LINES) {
          break;
        }
        if (!value || typeof value !== 'object') {
          continue;
        }
        const record = value as Record<string, unknown>;
        if (
          typeof record['productId'] !== 'string' ||
          record['productId'].trim() === '' ||
          typeof record['quantity'] !== 'number' ||
          !Number.isFinite(record['quantity']) ||
          record['quantity'] <= 0
        ) {
          continue;
        }
        const productId = record['productId'];
        const quantity = Math.min(MAX_QUANTITY, Math.max(1, Math.trunc(record['quantity'])));
        const existing = byId.get(productId);
        byId.set(
          productId,
          existing === undefined ? quantity : Math.min(MAX_QUANTITY, existing + quantity),
        );
      }
      return [...byId.entries()].map(([productId, quantity]) => ({ productId, quantity }));
    } catch {
      return [];
    }
  }
}
