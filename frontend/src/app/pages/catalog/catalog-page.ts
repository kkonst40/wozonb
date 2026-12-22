import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { catchError, of } from 'rxjs';

import { CatalogService } from '../../core/catalog.service';
import { CartService } from '../../core/cart.service';
import { errorMessage, formatMoney } from '../../core/api.utils';
import { MediaService } from '../../core/media.service';
import { primaryImage } from '../../core/media.utils';
import { MediaImage, Product } from '../../core/models/api.models';

@Component({
  selector: 'app-catalog-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Каталог товаров</h1>
      </div>
    </div>

    @if (banners().length > 0) {
      <section class="banner-strip" aria-label="Баннеры магазина">
        @for (banner of banners(); track banner.id) {
          <img [src]="banner.largeUrl" alt="Баннер магазина" />
        }
      </section>
    }

    @if (cart.error(); as cartError) {
      <div class="alert alert-error" style="margin-bottom: 14px">
        <div class="row">
          <span>{{ cartError }}</span>
          <button class="btn btn-ghost btn-sm" type="button" (click)="cart.dismissError()">Скрыть</button>
        </div>
      </div>
    }

    <form class="filters" (submit)="$event.preventDefault(); applySearch()">
      <div class="form-field grow">
        <label for="catalog-q">Поиск по названию</label>
        <input
          id="catalog-q"
          class="input"
          type="search"
          placeholder="Например, coffee"
          [value]="query()"
          (input)="onQueryInput($event)"
        />
      </div>
      <div class="form-field">
        <label for="catalog-sort">Сортировка</label>
        <select id="catalog-sort" class="select" [value]="sort()" (change)="onSortChange($event)">
          <option value="createdAt">По новизне</option>
          <option value="price">По цене</option>
          <option value="name">По названию</option>
        </select>
      </div>
      <div class="form-field">
        <label for="catalog-dir">Порядок</label>
        <select id="catalog-dir" class="select" [value]="direction()" (change)="onDirectionChange($event)">
          <option value="desc">По убыванию</option>
          <option value="asc">По возрастанию</option>
        </select>
      </div>
      <button class="btn" type="submit">Найти</button>
    </form>

    @if (loading()) {
      <div class="skeleton">Загрузка каталога…</div>
    } @else if (error()) {
      <div class="alert alert-error">{{ error() }}</div>
    } @else if (products().length === 0) {
      <div class="empty-state">Товары не найдены. Попробуйте изменить запрос.</div>
    } @else {
      <div class="product-grid">
        @for (product of products(); track product.id) {
          <article class="card product-card">
            <div class="product-cover">
              @if (cover(product); as image) {
                <img [src]="image.thumbUrl" [alt]="product.name" loading="lazy" />
              } @else {
                {{ product.name.slice(0, 1) }}
              }
            </div>
            <div class="row">
              @if (!product.active) {
                <span class="badge badge-danger">Неактивен</span>
              }
              @if (product.lowStock) {
                <span class="badge badge-warning">Мало на складе</span>
              }
            </div>
            <h3>{{ product.name }}</h3>
            <p class="description">{{ product.description || 'Описание не указано' }}</p>
            <div class="row">
              <span class="price">{{ money(product.unitPrice, product.currency) }}</span>
              <span class="muted small">В наличии: {{ product.availableQuantity }}</span>
            </div>
            <div class="row">
              <a class="btn btn-secondary btn-sm" [routerLink]="['/products', product.id]">Подробнее</a>
              <button
                class="btn btn-sm"
                type="button"
                [disabled]="!product.active || product.availableQuantity <= 0 || cart.loading() || cart.busy()"
                (click)="addToCart(product)"
              >
                В корзину
              </button>
            </div>
          </article>
        }
      </div>

      <div class="pagination">
        <button class="btn btn-secondary btn-sm" type="button" [disabled]="page() <= 0" (click)="goToPage(page() - 1)">
          Назад
        </button>
        <span class="muted small">
          Страница {{ page() + 1 }} из {{ totalPages() || 1 }} · всего {{ totalElements() }}
        </span>
        <button
          class="btn btn-secondary btn-sm"
          type="button"
          [disabled]="page() + 1 >= totalPages()"
          (click)="goToPage(page() + 1)"
        >
          Вперёд
        </button>
      </div>
    }
  `,
})
export class CatalogPage implements OnInit {
  private readonly catalogService = inject(CatalogService);
  private readonly mediaService = inject(MediaService);
  protected readonly cart = inject(CartService);

  protected readonly products = signal<Product[]>([]);
  protected readonly banners = signal<MediaImage[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly page = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly totalElements = signal(0);
  protected readonly query = signal('');
  protected readonly sort = signal('createdAt');
  protected readonly direction = signal<'asc' | 'desc'>('desc');

  private readonly pageSize = 12;

  ngOnInit(): void {
    this.cart.syncSession();
    this.mediaService
      .listBanners()
      .pipe(catchError(() => of([])))
      .subscribe((banners) => this.banners.set(banners));
    this.load(0);
  }

  protected cover(product: Product): MediaImage | null {
    return primaryImage(product.images);
  }

  protected load(page: number): void {
    this.loading.set(true);
    this.error.set(null);
    this.catalogService
      .list({
        page,
        size: this.pageSize,
        active: true,
        q: this.query().trim() || undefined,
        sort: this.sort(),
        direction: this.direction(),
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
    this.query.set((event.target as HTMLInputElement).value);
  }

  protected onSortChange(event: Event): void {
    this.sort.set((event.target as HTMLSelectElement).value);
  }

  protected onDirectionChange(event: Event): void {
    this.direction.set((event.target as HTMLSelectElement).value as 'asc' | 'desc');
  }

  protected applySearch(): void {
    this.load(0);
  }

  protected goToPage(page: number): void {
    if (page >= 0) {
      this.load(page);
    }
  }

  protected addToCart(product: Product): void {
    if (this.cart.loading() || this.cart.busy()) {
      return;
    }
    this.cart.add(product);
  }

  protected money(amount: number, currency: string): string {
    return formatMoney(amount, currency);
  }
}
