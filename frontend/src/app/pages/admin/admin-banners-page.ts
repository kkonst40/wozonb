import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';

import { errorMessage } from '../../core/api.utils';
import { MediaService } from '../../core/media.service';
import { validateImageFile } from '../../core/media.utils';
import { MediaImage } from '../../core/models/api.models';

const MAX_BANNERS = 10;

@Component({
  selector: 'app-admin-banners-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Баннеры</h1>
        <p>Баннеры на главной странице каталога.</p>
      </div>
    </div>

    <div class="stack">
      <section class="card stack">
        @if (error()) {
          <div class="alert alert-error">{{ error() }}</div>
        }
        @if (success()) {
          <div class="alert alert-success">{{ success() }}</div>
        }
        <div class="card-title-row">
          <h2 style="margin: 0">Изображения баннеров</h2>
          <span class="muted small">{{ banners().length }} из {{ maxBanners }}</span>
        </div>
        <div class="row">
          <label class="btn" [class.disabled]="busy() || banners().length >= maxBanners">
            Добавить баннер
            <input
              id="admin-banner-file"
              class="visually-hidden"
              type="file"
              accept="image/jpeg,image/png,image/webp"
              [disabled]="busy() || banners().length >= maxBanners"
              (change)="onFileSelected($event)"
            />
          </label>
          <span class="muted small">JPEG, PNG или WebP до 5 МБ. Баннеры показываются по порядку.</span>
        </div>
      </section>

      @if (loading()) {
        <div class="skeleton">Загружаем баннеры…</div>
      } @else if (banners().length === 0) {
        <div class="empty-state">Баннеров пока нет.</div>
      } @else {
        <div class="image-editor-grid">
          @for (banner of banners(); track banner.id; let index = $index) {
            <article class="image-editor-item banner-editor-item">
              <img [src]="banner.mediumUrl" [alt]="'Баннер ' + (index + 1)" />
              <div class="row">
                @if (index === 0) {
                  <span class="badge badge-accent">Первый</span>
                } @else {
                  <span class="muted small">Баннер {{ index + 1 }}</span>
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
                  [disabled]="busy() || index === banners().length - 1"
                  aria-label="Переместить позже"
                  (click)="move(index, 1)"
                >
                  →
                </button>
                <button
                  class="btn btn-danger-outline btn-sm"
                  type="button"
                  [disabled]="busy()"
                  (click)="remove(banner)"
                >
                  Удалить
                </button>
              </div>
            </article>
          }
        </div>
      }
    </div>
  `,
})
export class AdminBannersPage implements OnInit {
  private readonly mediaService = inject(MediaService);

  protected readonly banners = signal<MediaImage[]>([]);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly success = signal<string | null>(null);
  protected readonly maxBanners = MAX_BANNERS;

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.mediaService.listAdminBanners().subscribe({
      next: (banners) => {
        this.banners.set(banners);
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
    this.mediaService.uploadBanner(file).subscribe({
      next: () => {
        this.busy.set(false);
        this.success.set('Баннер загружен.');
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
    const current = this.banners();
    if (this.busy() || target < 0 || target >= current.length) {
      return;
    }
    const reordered = [...current];
    [reordered[index], reordered[target]] = [reordered[target], reordered[index]];
    this.error.set(null);
    this.success.set(null);
    this.busy.set(true);
    this.banners.set(reordered);
    this.mediaService.reorderBanners(reordered.map((banner) => banner.id)).subscribe({
      next: (banners) => {
        this.busy.set(false);
        this.banners.set(banners);
      },
      error: (exception: unknown) => {
        this.busy.set(false);
        this.banners.set(current);
        this.error.set(errorMessage(exception));
      },
    });
  }

  protected remove(banner: MediaImage): void {
    if (this.busy()) {
      return;
    }
    this.error.set(null);
    this.success.set(null);
    this.busy.set(true);
    this.mediaService.deleteBanner(banner.id).subscribe({
      next: () => {
        this.busy.set(false);
        this.success.set('Баннер удалён.');
        this.load();
      },
      error: (exception: unknown) => {
        this.busy.set(false);
        this.error.set(errorMessage(exception));
      },
    });
  }
}
