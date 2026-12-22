import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';

import { CatalogService } from '../../core/catalog.service';
import { CartService } from '../../core/cart.service';
import { errorMessage, formatMoney } from '../../core/api.utils';
import { primaryImage } from '../../core/media.utils';
import { MediaImage, Product } from '../../core/models/api.models';

@Component({
  selector: 'app-product-detail-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="row" style="margin-bottom: 14px">
      <a class="btn btn-ghost btn-sm" routerLink="/">← В каталог</a>
    </div>

    @if (loading()) {
      <div class="skeleton">Загрузка товара…</div>
    } @else if (error()) {
      <div class="alert alert-error">{{ error() }}</div>
    } @else if (product(); as item) {
      <article class="card stack" style="max-width: 760px">
        @if (item.images && item.images.length > 0) {
          <div class="product-gallery">
            <div class="product-gallery-main">
              @if (selectedImage(); as main) {
                <img [src]="main.largeUrl" [alt]="item.name" />
              }
            </div>
            @if (item.images.length > 1) {
              <div class="product-gallery-thumbs">
                @for (image of item.images; track image.id) {
                  <button
                    class="gallery-thumb"
                    type="button"
                    [class.active]="selectedImage()?.id === image.id"
                    (click)="selectImage(image)"
                    [attr.aria-label]="'Фото ' + (image.position + 1)"
                  >
                    <img [src]="image.thumbUrl" [alt]="item.name" loading="lazy" />
                  </button>
                }
              </div>
            }
          </div>
        } @else {
          <div class="product-cover product-cover-large">{{ item.name.slice(0, 1) }}</div>
        }
        <div class="row">
          @if (!item.active) {
            <span class="badge badge-danger">Неактивен</span>
          }
          @if (item.lowStock) {
            <span class="badge badge-warning">Мало на складе</span>
          }
        </div>
        <h1>{{ item.name }}</h1>
        <p class="muted">{{ item.description || 'Описание товара пока не заполнено.' }}</p>

        @if (cart.error(); as cartError) {
          <div class="alert alert-error">
            <div class="row">
              <span>{{ cartError }}</span>
              <button class="btn btn-ghost btn-sm" type="button" (click)="cart.dismissError()">Скрыть</button>
            </div>
          </div>
        }

        <div class="row">
          <span class="price">{{ money(item.unitPrice, item.currency) }}</span>
          <span class="muted small">Доступно: {{ item.availableQuantity }}</span>
        </div>
        <div class="row">
          <label class="small muted" for="quantity">Количество</label>
          <input
            id="quantity"
            class="input input-sm"
            type="number"
            min="1"
            max="999"
            [value]="quantity()"
            (input)="onQuantityInput($event)"
            (blur)="onQuantityBlur($event)"
          />
          <button
            class="btn"
            type="button"
            [disabled]="!item.active || item.availableQuantity <= 0 || cart.loading() || cart.busy()"
            (click)="addToCart(item)"
          >
            {{ cart.busy() ? 'Добавляем…' : 'Добавить в корзину' }}
          </button>
          <a class="btn btn-secondary" routerLink="/cart">Перейти в корзину</a>
        </div>
      </article>
    }
  `,
})
export class ProductDetailPage implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly catalogService = inject(CatalogService);
  protected readonly cart = inject(CartService);

  protected readonly product = signal<Product | null>(null);
  protected readonly selectedImage = signal<MediaImage | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly quantity = signal(1);

  ngOnInit(): void {
    this.cart.syncSession();
    const productId = this.route.snapshot.paramMap.get('productId');
    if (!productId) {
      this.error.set('Товар не указан');
      this.loading.set(false);
      return;
    }
    this.catalogService.get(productId).subscribe({
      next: (product) => {
        this.product.set(product);
        this.selectedImage.set(primaryImage(product.images));
        this.loading.set(false);
      },
      error: (exception: unknown) => {
        this.error.set(errorMessage(exception));
        this.loading.set(false);
      },
    });
  }

  protected selectImage(image: MediaImage): void {
    this.selectedImage.set(image);
  }

  protected onQuantityInput(event: Event): void {
    const value = Number((event.target as HTMLInputElement).value);
    this.quantity.set(
      Number.isFinite(value) && value > 0 ? Math.min(999, Math.trunc(value)) : 1,
    );
  }

  protected onQuantityBlur(event: Event): void {
    (event.target as HTMLInputElement).value = String(this.quantity());
  }

  protected addToCart(product: Product): void {
    if (this.cart.loading() || this.cart.busy()) {
      return;
    }
    this.cart.add(product, this.quantity());
  }

  protected money(amount: number, currency: string): string {
    return formatMoney(amount, currency);
  }
}
