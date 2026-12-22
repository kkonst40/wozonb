import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';

import { errorMessage, formatDateTime } from '../../core/api.utils';
import { AdminService } from '../../core/admin.service';
import { MediaImage, Seller } from '../../core/models/api.models';
import { ProfileImageEditor } from '../../shared/profile-image-editor';

@Component({
  selector: 'app-admin-sellers-page',
  imports: [ReactiveFormsModule, ProfileImageEditor],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Продавцы</h1>
        <p>Справочник продавцов.</p>
      </div>
      <button class="btn" type="button" (click)="openCreate()">Новый продавец</button>
    </div>

    @if (success()) {
      <div class="alert alert-success" style="margin-bottom: 14px">{{ success() }}</div>
    }

    @if (showCreate()) {
      <section class="card stack" style="margin-bottom: 16px">
        <div class="card-title-row">
          <h2>Новый продавец</h2>
        </div>
        @if (createError()) {
          <div class="alert alert-error">{{ createError() }}</div>
        }
        <form [formGroup]="createForm" (ngSubmit)="submitCreate()">
          <div class="form-grid">
            <div class="form-field">
              <label for="admin-seller-name">Название / имя продавца</label>
              <input
                id="admin-seller-name"
                class="input"
                type="text"
                maxlength="200"
                formControlName="name"
                autocomplete="organization"
              />
              @if (createForm.controls.name.touched && createForm.controls.name.invalid) {
                <span class="form-error">Укажите название или имя продавца (до 200 символов)</span>
              }
            </div>
            <div class="form-field">
              <label for="admin-seller-email">Email</label>
              <input
                id="admin-seller-email"
                class="input"
                type="email"
                maxlength="320"
                formControlName="email"
                autocomplete="off"
              />
              @if (createForm.controls.email.touched && createForm.controls.email.invalid) {
                <span class="form-error">Укажите корректный email</span>
              }
            </div>
          </div>
          <div class="form-field" style="max-width: 360px">
            <label for="admin-seller-password">Пароль</label>
            <input
              id="admin-seller-password"
              class="input"
              type="password"
              maxlength="72"
              formControlName="password"
              autocomplete="new-password"
            />
            @if (createForm.controls.password.touched && createForm.controls.password.invalid) {
              <span class="form-error">Пароль должен быть от 6 до 72 символов</span>
            }
          </div>
          <div class="row">
            <button class="btn" type="submit" [disabled]="creating()">
              {{ creating() ? 'Создаём…' : 'Создать продавца' }}
            </button>
            <button class="btn btn-secondary" type="button" [disabled]="creating()" (click)="closeCreate()">
              Отмена
            </button>
          </div>
        </form>
      </section>
    }

    @if (editing(); as seller) {
      <section class="card stack" style="margin-bottom: 16px">
        <div class="card-title-row">
          <h2>Изменить продавца</h2>
        </div>
        @if (editError()) {
          <div class="alert alert-error">{{ editError() }}</div>
        }
        <form [formGroup]="editForm" (ngSubmit)="submitEdit()">
          <div class="form-grid">
            <div class="form-field">
              <label for="admin-edit-seller-name">Название / имя продавца</label>
              <input
                id="admin-edit-seller-name"
                class="input"
                type="text"
                maxlength="200"
                formControlName="name"
                autocomplete="organization"
              />
              @if (editForm.controls.name.touched && editForm.controls.name.invalid) {
                <span class="form-error">Укажите название или имя продавца (до 200 символов)</span>
              }
            </div>
            <div class="form-field">
              <label for="admin-edit-seller-email">Email</label>
              <input
                id="admin-edit-seller-email"
                class="input"
                type="email"
                maxlength="320"
                formControlName="email"
                autocomplete="off"
              />
              @if (editForm.controls.email.touched && editForm.controls.email.invalid) {
                <span class="form-error">Укажите корректный email</span>
              }
            </div>
          </div>
          <div class="row">
            <button class="btn" type="submit" [disabled]="updating()">
              {{ updating() ? 'Сохраняем…' : 'Сохранить' }}
            </button>
            <button class="btn btn-secondary" type="button" [disabled]="updating()" (click)="cancelEdit()">
              Отмена
            </button>
          </div>
        </form>
      </section>
    }

    @if (loading()) {
      <div class="skeleton">Загружаем продавцов…</div>
    } @else if (error()) {
      <div class="alert alert-error">{{ error() }}</div>
    } @else if (sellers().length === 0) {
      <div class="empty-state">Продавцов пока нет.</div>
    } @else {
      <div class="list">
        @for (seller of sellers(); track seller.sellerId) {
          <article class="card list-card">
            <div class="row" style="align-items: flex-start">
              <app-profile-image-editor
                kind="seller"
                [targetId]="seller.sellerId"
                [image]="seller.logo ?? null"
                [fallback]="seller.name"
                [compact]="true"
                (changed)="onImageChanged(seller, $event)"
              />
              <div>
                <strong>{{ seller.name }}</strong>
                <div class="small">{{ seller.email }}</div>
                <div class="muted small" style="margin-top: 4px">
                  Создан: {{ date(seller.createdAt) }} · обновлён: {{ date(seller.updatedAt) }}
                </div>
              </div>
            </div>
            <div class="row">
              <button class="btn btn-secondary btn-sm" type="button" (click)="startEdit(seller)">
                Изменить
              </button>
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
export class AdminSellersPage implements OnInit {
  private readonly admin = inject(AdminService);

  protected readonly sellers = signal<Seller[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly success = signal<string | null>(null);
  protected readonly page = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly totalElements = signal(0);

  protected readonly showCreate = signal(false);
  protected readonly creating = signal(false);
  protected readonly createError = signal<string | null>(null);
  protected readonly createForm = new FormGroup({
    name: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(200)],
    }),
    email: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.email, Validators.maxLength(320)],
    }),
    password: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.minLength(6), Validators.maxLength(72)],
    }),
  });

  protected readonly editing = signal<Seller | null>(null);
  protected readonly updating = signal(false);
  protected readonly editError = signal<string | null>(null);
  protected readonly editForm = new FormGroup({
    name: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(200)],
    }),
    email: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.email, Validators.maxLength(320)],
    }),
  });

  ngOnInit(): void {
    this.load(0);
  }

  protected load(page: number): void {
    this.loading.set(true);
    this.error.set(null);
    this.admin.listSellers({ page, size: 10 }).subscribe({
      next: (result) => {
        this.sellers.set(result.items);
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

  protected openCreate(): void {
    this.editing.set(null);
    this.editError.set(null);
    this.createError.set(null);
    this.success.set(null);
    this.createForm.reset({ name: '', email: '', password: '' });
    this.showCreate.set(true);
  }

  protected closeCreate(): void {
    this.showCreate.set(false);
    this.createError.set(null);
  }

  protected submitCreate(): void {
    this.createError.set(null);
    this.success.set(null);
    if (this.createForm.invalid || this.creating()) {
      this.createForm.markAllAsTouched();
      return;
    }
    const raw = this.createForm.getRawValue();
    const name = raw.name.trim();
    const email = raw.email.trim();
    if (!name || !email) {
      this.createForm.markAllAsTouched();
      return;
    }
    this.creating.set(true);
    this.admin.createSeller({ name, email, password: raw.password }).subscribe({
      next: () => {
        this.creating.set(false);
        this.showCreate.set(false);
        this.createForm.reset({ name: '', email: '', password: '' });
        this.success.set('Продавец создан.');
        this.load(0);
      },
      error: (exception: unknown) => {
        this.creating.set(false);
        this.createError.set(errorMessage(exception));
      },
    });
  }

  protected startEdit(seller: Seller): void {
    this.showCreate.set(false);
    this.createError.set(null);
    this.success.set(null);
    this.editError.set(null);
    this.editing.set(seller);
    this.editForm.setValue({ name: seller.name, email: seller.email });
  }

  protected cancelEdit(): void {
    this.editing.set(null);
    this.editError.set(null);
  }

  protected submitEdit(): void {
    const seller = this.editing();
    if (!seller) {
      return;
    }
    this.editError.set(null);
    this.success.set(null);
    if (this.editForm.invalid || this.updating()) {
      this.editForm.markAllAsTouched();
      return;
    }
    const raw = this.editForm.getRawValue();
    const name = raw.name.trim();
    const email = raw.email.trim();
    if (!name || !email) {
      this.editForm.markAllAsTouched();
      return;
    }
    this.updating.set(true);
    this.admin.updateSeller(seller.sellerId, { name, email }).subscribe({
      next: (updated) => {
        this.updating.set(false);
        this.editing.set(null);
        this.sellers.update((items) =>
          items.map((item) => (item.sellerId === updated.sellerId ? updated : item)),
        );
        this.success.set('Данные продавца сохранены.');
      },
      error: (exception: unknown) => {
        this.updating.set(false);
        this.editError.set(errorMessage(exception));
      },
    });
  }

  protected date(value: string): string {
    return formatDateTime(value);
  }

  protected onImageChanged(seller: Seller, logo: MediaImage | null): void {
    this.sellers.update((items) =>
      items.map((item) => (item.sellerId === seller.sellerId ? { ...item, logo } : item)),
    );
    this.success.set(logo ? 'Логотип продавца сохранён.' : 'Логотип продавца удалён.');
  }
}
