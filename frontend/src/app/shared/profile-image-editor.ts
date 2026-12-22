import {
  ChangeDetectionStrategy,
  Component,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { errorMessage } from '../core/api.utils';
import { MediaService } from '../core/media.service';
import { validateImageFile } from '../core/media.utils';
import { MediaImage } from '../core/models/api.models';
import { SessionService } from '../core/session.service';

@Component({
  selector: 'app-profile-image-editor',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="profile-image-editor" [class.compact]="compact()">
      <div class="profile-image-preview" [class.round]="kind() === 'customer'">
        @if (imageState(); as current) {
          <img [src]="current.thumbUrl" [alt]="kind() === 'customer' ? 'Аватар' : 'Логотип'" />
        } @else {
          <span>{{ initial() }}</span>
        }
      </div>
      <div class="profile-image-actions">
        <div class="row">
          <label class="btn btn-secondary btn-sm" [class.disabled]="busy()">
            {{ imageState() ? 'Заменить фото' : actionLabel() }}
            <input
              class="visually-hidden"
              type="file"
              accept="image/jpeg,image/png,image/webp"
              [disabled]="busy()"
              (change)="onFileSelected($event)"
            />
          </label>
          @if (imageState()) {
            <button class="btn btn-danger-outline btn-sm" type="button" [disabled]="busy()" (click)="remove()">
              Удалить
            </button>
          }
        </div>
        @if (error()) {
          <span class="form-error">{{ error() }}</span>
        }
      </div>
    </div>
  `,
})
export class ProfileImageEditor {
  readonly kind = input.required<'customer' | 'seller'>();
  readonly targetId = input<string | null>(null);
  readonly image = input<MediaImage | null | undefined>(null);
  readonly fallback = input('');
  readonly compact = input(false);
  readonly changed = output<MediaImage | null>();

  private readonly mediaService = inject(MediaService);
  private readonly session = inject(SessionService);

  protected readonly imageState = signal<MediaImage | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  constructor() {
    effect(() => {
      this.imageState.set(this.image() ?? null);
    });
  }

  protected initial(): string {
    const source = (this.fallback() || '').trim();
    return source ? source.slice(0, 1).toUpperCase() : '?';
  }

  protected actionLabel(): string {
    return this.kind() === 'customer' ? 'Загрузить аватар' : 'Загрузить логотип';
  }

  protected onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) {
      return;
    }
    this.error.set(null);
    const validation = validateImageFile(file);
    if (validation) {
      this.error.set(validation);
      return;
    }
    this.busy.set(true);
    const targetId = this.targetId();
    const kind = this.kind();
    const request =
      kind === 'customer'
        ? targetId
          ? this.mediaService.uploadAdminCustomerAvatar(targetId, file)
          : this.mediaService.uploadCustomerAvatar(file)
        : targetId
          ? this.mediaService.uploadAdminSellerLogo(targetId, file)
          : this.mediaService.uploadSellerLogo(file);
    request.subscribe({
      next: (image) => {
        this.busy.set(false);
        this.apply(image);
      },
      error: (exception: unknown) => {
        this.busy.set(false);
        this.error.set(errorMessage(exception));
      },
    });
  }

  protected remove(): void {
    if (this.busy()) {
      return;
    }
    this.error.set(null);
    this.busy.set(true);
    const targetId = this.targetId();
    const kind = this.kind();
    const request =
      kind === 'customer'
        ? targetId
          ? this.mediaService.deleteAdminCustomerAvatar(targetId)
          : this.mediaService.deleteCustomerAvatar()
        : targetId
          ? this.mediaService.deleteAdminSellerLogo(targetId)
          : this.mediaService.deleteSellerLogo();
    request.subscribe({
      next: () => {
        this.busy.set(false);
        this.apply(null);
      },
      error: (exception: unknown) => {
        this.busy.set(false);
        this.error.set(errorMessage(exception));
      },
    });
  }

  private apply(image: MediaImage | null): void {
    this.imageState.set(image);
    if (!this.targetId()) {
      if (this.kind() === 'customer') {
        this.session.applyCustomerAvatar(image);
      } else {
        this.session.applySellerLogo(image);
      }
    }
    this.changed.emit(image);
  }
}
