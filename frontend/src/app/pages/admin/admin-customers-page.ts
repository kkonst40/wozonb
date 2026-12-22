import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';

import { errorMessage, formatDateTime } from '../../core/api.utils';
import { AdminService } from '../../core/admin.service';
import { Customer, MediaImage } from '../../core/models/api.models';
import { ProfileImageEditor } from '../../shared/profile-image-editor';

@Component({
  selector: 'app-admin-customers-page',
  imports: [ReactiveFormsModule, ProfileImageEditor],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Клиенты</h1>
        <p>Справочник покупателей.</p>
      </div>
      <button class="btn" type="button" (click)="openCreate()">Новый клиент</button>
    </div>

    @if (success()) {
      <div class="alert alert-success" style="margin-bottom: 14px">{{ success() }}</div>
    }

    @if (showCreate()) {
      <section class="card stack" style="margin-bottom: 16px">
        <div class="card-title-row">
          <h2>Новый клиент</h2>
        </div>
        @if (createError()) {
          <div class="alert alert-error">{{ createError() }}</div>
        }
        <form [formGroup]="createForm" (ngSubmit)="submitCreate()">
          <div class="form-grid">
            <div class="form-field">
              <label for="admin-customer-email">Email</label>
              <input
                id="admin-customer-email"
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
            <div class="form-field">
              <label for="admin-customer-name">Имя</label>
              <input
                id="admin-customer-name"
                class="input"
                type="text"
                maxlength="200"
                formControlName="name"
                autocomplete="off"
              />
              @if (createForm.controls.name.touched && createForm.controls.name.invalid) {
                <span class="form-error">Имя не должно превышать 200 символов</span>
              }
            </div>
          </div>
          <div class="form-field" style="max-width: 360px">
            <label for="admin-customer-password">Пароль</label>
            <input
              id="admin-customer-password"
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
              {{ creating() ? 'Создаём…' : 'Создать клиента' }}
            </button>
            <button class="btn btn-secondary" type="button" [disabled]="creating()" (click)="closeCreate()">
              Отмена
            </button>
          </div>
        </form>
      </section>
    }

    @if (editing(); as customer) {
      <section class="card stack" style="margin-bottom: 16px">
        <div class="card-title-row">
          <h2>Изменить клиента</h2>
        </div>
        @if (editError()) {
          <div class="alert alert-error">{{ editError() }}</div>
        }
        <form [formGroup]="editForm" (ngSubmit)="submitEdit()">
          <div class="form-grid">
            <div class="form-field">
              <label for="admin-edit-customer-email">Email</label>
              <input
                id="admin-edit-customer-email"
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
            <div class="form-field">
              <label for="admin-edit-customer-name">Имя</label>
              <input
                id="admin-edit-customer-name"
                class="input"
                type="text"
                maxlength="200"
                formControlName="name"
                autocomplete="off"
              />
              @if (editForm.controls.name.touched && editForm.controls.name.invalid) {
                <span class="form-error">Имя не должно превышать 200 символов</span>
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
      <div class="skeleton">Загружаем клиентов…</div>
    } @else if (error()) {
      <div class="alert alert-error">{{ error() }}</div>
    } @else if (customers().length === 0) {
      <div class="empty-state">Клиентов пока нет.</div>
    } @else {
      <div class="list">
        @for (customer of customers(); track customer.customerId) {
          <article class="card list-card">
            <div class="row" style="align-items: flex-start">
              <app-profile-image-editor
                kind="customer"
                [targetId]="customer.customerId"
                [image]="customer.avatar ?? null"
                [fallback]="customer.name || customer.email"
                [compact]="true"
                (changed)="onImageChanged(customer, $event)"
              />
              <div>
                <div class="row">
                  <strong>{{ customer.name || 'Имя не указано' }}</strong>
                </div>
                <div class="small">{{ customer.email }}</div>
                <div class="muted small" style="margin-top: 4px">
                  Создан: {{ date(customer.createdAt) }} · обновлён: {{ date(customer.updatedAt) }}
                </div>
              </div>
            </div>
            <div class="row">
              <button class="btn btn-secondary btn-sm" type="button" (click)="startEdit(customer)">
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
export class AdminCustomersPage implements OnInit {
  private readonly admin = inject(AdminService);

  protected readonly customers = signal<Customer[]>([]);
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
    email: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.email, Validators.maxLength(320)],
    }),
    name: new FormControl('', {
      nonNullable: true,
      validators: [Validators.maxLength(200)],
    }),
    password: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.minLength(6), Validators.maxLength(72)],
    }),
  });

  protected readonly editing = signal<Customer | null>(null);
  protected readonly updating = signal(false);
  protected readonly editError = signal<string | null>(null);
  protected readonly editForm = new FormGroup({
    email: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.email, Validators.maxLength(320)],
    }),
    name: new FormControl('', {
      nonNullable: true,
      validators: [Validators.maxLength(200)],
    }),
  });

  ngOnInit(): void {
    this.load(0);
  }

  protected load(page: number): void {
    this.loading.set(true);
    this.error.set(null);
    this.admin.listCustomers({ page, size: 10 }).subscribe({
      next: (result) => {
        this.customers.set(result.items);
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
    this.createForm.reset({ email: '', name: '', password: '' });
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
    const email = raw.email.trim();
    if (!email) {
      this.createForm.markAllAsTouched();
      return;
    }
    this.creating.set(true);
    this.admin
      .createCustomer({ email, name: raw.name.trim() || null, password: raw.password })
      .subscribe({
        next: () => {
          this.creating.set(false);
          this.showCreate.set(false);
          this.createForm.reset({ email: '', name: '', password: '' });
          this.success.set('Клиент создан.');
          this.load(0);
        },
        error: (exception: unknown) => {
          this.creating.set(false);
          this.createError.set(errorMessage(exception));
        },
      });
  }

  protected startEdit(customer: Customer): void {
    this.showCreate.set(false);
    this.createError.set(null);
    this.success.set(null);
    this.editError.set(null);
    this.editing.set(customer);
    this.editForm.setValue({ email: customer.email, name: customer.name ?? '' });
  }

  protected cancelEdit(): void {
    this.editing.set(null);
    this.editError.set(null);
  }

  protected submitEdit(): void {
    const customer = this.editing();
    if (!customer) {
      return;
    }
    this.editError.set(null);
    this.success.set(null);
    if (this.editForm.invalid || this.updating()) {
      this.editForm.markAllAsTouched();
      return;
    }
    const raw = this.editForm.getRawValue();
    const email = raw.email.trim();
    if (!email) {
      this.editForm.markAllAsTouched();
      return;
    }
    this.updating.set(true);
    this.admin.updateCustomer(customer.customerId, { email, name: raw.name.trim() || null }).subscribe({
      next: (updated) => {
        this.updating.set(false);
        this.editing.set(null);
        this.customers.update((items) =>
          items.map((item) => (item.customerId === updated.customerId ? updated : item)),
        );
        this.success.set('Данные клиента сохранены.');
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

  protected onImageChanged(customer: Customer, avatar: MediaImage | null): void {
    this.customers.update((items) =>
      items.map((item) =>
        item.customerId === customer.customerId ? { ...item, avatar } : item,
      ),
    );
    this.success.set(avatar ? 'Аватар клиента сохранён.' : 'Аватар клиента удалён.');
  }
}
