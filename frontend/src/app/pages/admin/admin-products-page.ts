import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { catchError, of } from 'rxjs';

import { errorMessage, formatMoney } from '../../core/api.utils';
import { AdminService } from '../../core/admin.service';
import { AdminProduct, Seller } from '../../core/models/api.models';

@Component({
  selector: 'app-admin-products-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Товары и склад</h1>
        <p>Управление товарами, остатками и корректировками.</p>
      </div>
      <a class="btn" routerLink="/admin/products/new">Новый товар</a>
    </div>

    <div class="filters">
      <div class="form-field grow">
        <label for="admin-product-q">Поиск по названию или артикулу</label>
        <input
          id="admin-product-q"
          class="input"
          type="search"
          placeholder="Например, Coffee или COFFEE"
          [value]="q()"
          (input)="onQueryInput($event)"
          (keyup.enter)="applyFilters()"
        />
      </div>
      <div class="form-field">
        <label for="admin-product-active">Статус</label>
        <select id="admin-product-active" class="select" [value]="active()" (change)="onActiveChange($event)">
          <option value="">Все товары</option>
          <option value="true">Активные</option>
          <option value="false">Неактивные</option>
        </select>
      </div>
      <div class="form-field">
        <label for="admin-product-seller">Продавец</label>
        <select id="admin-product-seller" class="select" [value]="sellerId()" (change)="onSellerChange($event)">
          <option value="">Все продавцы</option>
          @for (seller of sellers(); track seller.sellerId) {
            <option [value]="seller.sellerId">{{ seller.name }}</option>
          }
        </select>
      </div>
      <button class="btn btn-secondary" type="button" (click)="applyFilters()">Найти</button>
    </div>

    @if (loading()) {
      <div class="skeleton">Загружаем товары…</div>
    } @else if (error()) {
      <div class="alert alert-error">{{ error() }}</div>
    } @else if (products().length === 0) {
      <div class="empty-state">
        <p>Товары не найдены.</p>
        <a class="btn" routerLink="/admin/products/new">Создать товар</a>
      </div>
    } @else {
      <div class="list">
        @for (product of products(); track product.id) {
          <article class="card list-card">
            <div>
              <div class="row">
                <strong>{{ product.name }}</strong>
                <span class="badge badge-accent">{{ product.sku }}</span>
                @if (product.active) {
                  <span class="badge badge-success">Активен</span>
                } @else {
                  <span class="badge badge-danger">Неактивен</span>
                }
                @if (product.lowStock) {
                  <span class="badge badge-warning">Низкий остаток</span>
                }
              </div>
              <div class="muted small" style="margin-top: 4px">
                {{ product.description || 'Описание не заполнено' }}
              </div>
              <div class="muted small" style="margin-top: 4px">
                Продавец: {{ sellerName(product.sellerId) }} · доступно: {{ product.availableQuantity }} шт.
              </div>
            </div>
            <div class="row">
              <span class="price">{{ money(product.unitPrice, product.currency) }}</span>
              <a class="btn btn-secondary btn-sm" [routerLink]="['/admin/products', product.id]">Открыть</a>
            </div>
          </article>
        }
      </div>

      <div class="pagination">
        <button class="btn btn-secondary btn-sm" type="button" [disabled]="page() <= 0" (click)="load(page() - 1)">
          Назад
        </button>
        <span class="muted small">Страница {{ page() + 1 }} из {{ totalPages() || 1 }} · всего {{ totalElements() }}</span>
        <button
          class="btn btn-secondary btn-sm"
          type="button"
          [disabled]="page() + 1 >= totalPages()"
          (click)="load(page() + 1)"
        >
          Вперёд
        </button>
      </div>
    }
  `,
})
export class AdminProductsPage implements OnInit {
  private readonly admin = inject(AdminService);

  protected readonly products = signal<AdminProduct[]>([]);
  protected readonly sellers = signal<Seller[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly page = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly totalElements = signal(0);
  protected readonly q = signal('');
  protected readonly active = signal('');
  protected readonly sellerId = signal('');

  ngOnInit(): void {
    this.admin
      .listAllSellers()
      .pipe(catchError(() => of([])))
      .subscribe((sellers) => this.sellers.set(sellers));
    this.load(0);
  }

  protected load(page: number): void {
    this.loading.set(true);
    this.error.set(null);
    const query = this.q().trim();
    const active = this.active() === '' ? null : this.active() === 'true';
    this.admin
      .listProducts({
        page,
        size: 10,
        q: query || null,
        active: active ?? undefined,
        sellerId: this.sellerId() || null,
        sort: 'createdAt',
        direction: 'desc',
      })
      .subscribe({
        next: (result) => {
          this.products.set(result.items);
          this.page.set(result.page);
          this.totalPages.set(result.totalPages);
          this.totalElements.set(result.totalElements);
          this.loading.set(false);
        },
        error: (exception: unknown) => {
          this.error.set(errorMessage(exception));
          this.loading.set(false);
        },
      });
  }

  protected onQueryInput(event: Event): void {
    this.q.set((event.target as HTMLInputElement).value);
  }

  protected onActiveChange(event: Event): void {
    this.active.set((event.target as HTMLSelectElement).value);
    this.load(0);
  }

  protected onSellerChange(event: Event): void {
    this.sellerId.set((event.target as HTMLSelectElement).value);
    this.load(0);
  }

  protected applyFilters(): void {
    this.load(0);
  }

  protected sellerName(sellerId: string): string {
    return this.sellers().find((seller) => seller.sellerId === sellerId)?.name ?? '—';
  }

  protected money(amount: number, currency: string): string {
    return formatMoney(amount, currency);
  }
}
