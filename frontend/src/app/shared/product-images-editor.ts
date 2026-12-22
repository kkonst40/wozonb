import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';

import { errorMessage } from '../core/api.utils';
import { MediaService } from '../core/media.service';
import { validateImageFile } from '../core/media.utils';
import { MediaImage } from '../core/models/api.models';

const MAX_IMAGES = 10;

@Component({
  selector: 'app-product-images-editor',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="card stack">
      <div class="card-title-row">
        <h2 style="margin: 0">Фотографии товара</h2>
        <span class="muted small">{{ images().length }} из {{ maxImages }}</span>
      </div>

      @if (error()) {
        <div class="alert alert-error">{{ error() }}</div>
      }
      @if (success()) {
        <div class="alert alert-success">{{ success() }}</div>
      }

      <div class="row">
        <label class="btn btn-secondary btn-sm" [class.disabled]="busy() || images().length >= maxImages">
          Добавить фото
          <input
            id="product-image-file"
            class="visually-hidden"
            type="file"
            accept="image/jpeg,image/png,image/webp"
            [disabled]="busy() || images().length >= maxImages"
            (change)="onFileSelected($event)"
          />
        </label>
        <span class="muted small">JPEG, PNG или WebP до 5 МБ. Главное фото показывается в каталоге.</span>
      </div>

      @if (loading()) {
        <div class="skeleton">Загружаем фотографии…</div>
      } @else if (images().length === 0) {
        <div class="empty-state">Фотографий пока нет.</div>
      } @else {
        <div class="image-editor-grid">
          @for (image of images(); track image.id; let index = $index) {
            <article class="image-editor-item">
              <img [src]="image.thumbUrl" [alt]="'Фото ' + (index + 1)" />
              <div class="row">
                @if (index === 0) {
                  <span class="badge badge-accent">Главное</span>
                } @else {
                  <button
                    class="btn btn-secondary btn-sm"
                    type="button"
                    [disabled]="busy()"
                    (click)="makePrimary(index)"
                  >
                    Сделать главным
                  </button>
                }
              </div>
              <div class="row">
                <button
                  class="btn btn-secondary btn-sm"
                  type="button"
                  [disabled]="busy() || index === 0"
                  aria-label="Переместить раньше"
                  (click)="move(index, -1)"
                >
                  ←
                </button>
                <button
                  class="btn btn-secondary btn-sm"
                  type="button"
                  [disabled]="busy() || index === images().length - 1"
                  aria-label="Переместить позже"
                  (click)="move(index, 1)"
                >
                  →
                </button>
                <button
                  class="btn btn-danger-outline btn-sm"
                  type="button"
                  [disabled]="busy()"
                  (click)="remove(image)"
                >
                  Удалить
                </button>
              </div>
            </article>
          }
        </div>
      }
    </section>
  `,
})
export class ProductImagesEditor implements OnInit {
  readonly mode = input.required<'seller' | 'admin'>();
  readonly productId = input.required<string>();

  private readonly mediaService = inject(MediaService);

  protected readonly maxImages = MAX_IMAGES;
  protected readonly images = signal<MediaImage[]>([]);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly success = signal<string | null>(null);

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.listImages().subscribe({
      next: (images) => {
        this.images.set(images);
        this.loading.set(false);
      },
      error: (exception: unknown) => {
        this.error.set(errorMessage(exception));
        this.loading.set(false);
      },
    });
  }

  protected onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) {
      return;
    }
    this.error.set(null);
    this.success.set(null);
    const validation = validateImageFile(file);
    if (validation) {
      this.error.set(validation);
      return;
    }
    this.busy.set(true);
    this.upload(file).subscribe({
      next: () => {
        this.busy.set(false);
        this.success.set('Фото загружено.');
        this.load();
      },
      error: (exception: unknown) => {
        this.busy.set(false);
        this.error.set(errorMessage(exception));
      },
    });
  }

  protected remove(image: MediaImage): void {
    if (this.busy()) {
      return;
    }
    this.error.set(null);
    this.success.set(null);
    this.busy.set(true);
    this.removeImage(image.id).subscribe({
      next: () => {
        this.busy.set(false);
        this.success.set('Фото удалено.');
        this.load();
      },
      error: (exception: unknown) => {
        this.busy.set(false);
        this.error.set(errorMessage(exception));
      },
    });
  }

  protected move(index: number, delta: number): void {
    const target = index + delta;
    const current = this.images();
    if (this.busy() || target < 0 || target >= current.length) {
      return;
    }
    const reordered = [...current];
    [reordered[index], reordered[target]] = [reordered[target], reordered[index]];
    this.applyOrder(reordered);
  }

  protected makePrimary(index: number): void {
    const current = this.images();
    if (this.busy() || index <= 0) {
      return;
    }
    const reordered = [current[index], ...current.slice(0, index), ...current.slice(index + 1)];
    this.applyOrder(reordered);
  }

  private applyOrder(reordered: MediaImage[]): void {
    const previous = this.images();
    this.error.set(null);
    this.success.set(null);
    this.busy.set(true);
    this.images.set(reordered);
    this.reorderImages(reordered.map((image) => image.id)).subscribe({
      next: (images) => {
        this.busy.set(false);
        this.images.set(images);
      },
      error: (exception: unknown) => {
        this.busy.set(false);
        this.images.set(previous);
        this.error.set(errorMessage(exception));
      },
    });
  }

  private listImages() {
    return this.mode() === 'seller'
      ? this.mediaService.listSellerProductImages(this.productId())
      : this.mediaService.listAdminProductImages(this.productId());
  }

  private upload(file: File) {
    return this.mode() === 'seller'
      ? this.mediaService.uploadSellerProductImage(this.productId(), file)
      : this.mediaService.uploadAdminProductImage(this.productId(), file);
  }

  private removeImage(mediaId: string) {
    return this.mode() === 'seller'
      ? this.mediaService.deleteSellerProductImage(this.productId(), mediaId)
      : this.mediaService.deleteAdminProductImage(this.productId(), mediaId);
  }

  private reorderImages(mediaIds: string[]) {
    return this.mode() === 'seller'
      ? this.mediaService.reorderSellerProductImages(this.productId(), mediaIds)
      : this.mediaService.reorderAdminProductImages(this.productId(), mediaIds);
  }
}
