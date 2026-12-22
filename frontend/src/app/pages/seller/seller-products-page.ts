import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { errorMessage, formatMoney } from '../../core/api.utils';
import { AdminProduct } from '../../core/models/api.models';
import { SellerService } from '../../core/seller.service';

@Component({
  selector: 'app-seller-products-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Товары и остатки</h1>
        <p>Товары вашего магазина: карточки, остатки и склад.</p>
      </div>
      <a class="btn" routerLink="/seller/products/new">Новый товар</a>
    </div>

    <div class="filters">
      <div class="form-field grow">
        <label for="seller-product-q">Поиск по названию или артикулу</label>
        <input
          id="seller-product-q"
          class="input"
          type="search"
          placeholder="Например, Coffee или COFFEE"
          [value]="q()"
          (input)="onQueryInput($event)"
          (keyup.enter)="applyFilters()"
        />
      </div>
      <div class="form-field">
        <label for="seller-product-active">Статус</label>
        <select id="seller-product-active" class="select" [value]="active()" (change)="onActiveChange($event)">
          <option value="">Все товары</option>
          <option value="true">Активные</option>
          <option value="false">Неактивные</option>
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
        <a class="btn" routerLink="/seller/products/new">Создать первый товар</a>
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
                Доступно: {{ product.availableQuantity }} шт.
              </div>
            </div>
            <div class="row">
              <span class="price">{{ money(product.unitPrice, product.currency) }}</span>
              <a class="btn btn-secondary btn-sm" [routerLink]="['/seller/products', product.id]">Открыть</a>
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
export class SellerProductsPage implements OnInit {
  private readonly sellerService = inject(SellerService);

  protected readonly products = signal<AdminProduct[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly page = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly totalElements = signal(0);
  protected readonly q = signal('');
  protected readonly active = signal('');

  ngOnInit(): void {
    this.load(0);
  }

  protected load(page: number): void {
    this.loading.set(true);
    this.error.set(null);
    const query = this.q().trim();
    const active = this.active() === '' ? null : this.active() === 'true';
    this.sellerService
      .listProducts({
        page,
        size: 10,
        q: query || null,
        active,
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

  protected applyFilters(): void {
    this.load(0);
  }

  protected money(amount: number, currency: string): string {
    return formatMoney(amount, currency);
  }
}
