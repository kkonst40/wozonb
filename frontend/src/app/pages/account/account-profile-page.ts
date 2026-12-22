import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';

import { errorMessage, formatDateTime } from '../../core/api.utils';
import { SessionService } from '../../core/session.service';
import { ProfileImageEditor } from '../../shared/profile-image-editor';

@Component({
  selector: 'app-account-profile-page',
  imports: [ReactiveFormsModule, ProfileImageEditor],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack">
      @if (session.customer(); as customer) {
        <section class="card" style="max-width: 720px">
          <h2>Фото профиля</h2>
          <app-profile-image-editor
            kind="customer"
            [image]="customer.avatar ?? null"
            [fallback]="customer.name || customer.email"
          />
        </section>
      }

      <section class="card" style="max-width: 720px">
        <h2>Профиль покупателя</h2>
        <p class="muted small">Email используется для входа в аккаунт.</p>

        @if (error()) {
          <div class="alert alert-error" style="margin-bottom: 12px">{{ error() }}</div>
        }
        @if (success()) {
          <div class="alert alert-success" style="margin-bottom: 12px">{{ success() }}</div>
        }

        <form [formGroup]="form" (ngSubmit)="submit()">
          <div class="form-field">
            <label for="profile-email">Email</label>
            <input id="profile-email" class="input" type="email" formControlName="email" autocomplete="email" />
            @if (form.controls.email.touched && form.controls.email.invalid) {
              <span class="form-error">Укажите корректный email</span>
            }
          </div>
          <div class="form-field">
            <label for="profile-name">Имя</label>
            <input id="profile-name" class="input" type="text" formControlName="name" autocomplete="name" />
            @if (form.controls.name.touched && form.controls.name.invalid) {
              <span class="form-error">Имя не должно превышать 200 символов</span>
            }
          </div>

          <button class="btn" type="submit" [disabled]="saving()">
            {{ saving() ? 'Сохраняем…' : 'Сохранить профиль' }}
          </button>
        </form>
      </section>

      <section class="card" style="max-width: 720px">
        <h2>Смена пароля</h2>
        <p class="muted small">После смены пароля потребуется войти заново.</p>

        @if (passwordError()) {
          <div class="alert alert-error" style="margin-bottom: 12px">{{ passwordError() }}</div>
        }
        @if (passwordSuccess()) {
          <div class="alert alert-success" style="margin-bottom: 12px">{{ passwordSuccess() }}</div>
        }

        <form [formGroup]="passwordForm" (ngSubmit)="submitPassword()">
          <div class="form-field">
            <label for="profile-current-password">Текущий пароль</label>
            <input
              id="profile-current-password"
              class="input"
              type="password"
              maxlength="72"
              formControlName="currentPassword"
              autocomplete="current-password"
            />
            @if (passwordForm.controls.currentPassword.touched && passwordForm.controls.currentPassword.invalid) {
              <span class="form-error">Введите текущий пароль</span>
            }
          </div>
          <div class="form-field">
            <label for="profile-new-password">Новый пароль</label>
            <input
              id="profile-new-password"
              class="input"
              type="password"
              maxlength="72"
              formControlName="newPassword"
              autocomplete="new-password"
            />
            @if (passwordForm.controls.newPassword.touched && passwordForm.controls.newPassword.invalid) {
              <span class="form-error">Пароль должен быть от 6 до 72 символов</span>
            }
          </div>
          <div class="form-field">
            <label for="profile-confirm-password">Повторите новый пароль</label>
            <input
              id="profile-confirm-password"
              class="input"
              type="password"
              maxlength="72"
              formControlName="confirmPassword"
              autocomplete="new-password"
            />
            @if (passwordForm.controls.confirmPassword.touched && passwordForm.controls.confirmPassword.invalid) {
              <span class="form-error">Повторите новый пароль</span>
            }
          </div>

          <button class="btn btn-danger-outline" type="submit" [disabled]="passwordSaving()">
            {{ passwordSaving() ? 'Меняем пароль…' : 'Сменить пароль' }}
          </button>
        </form>
      </section>

      @if (session.customer(); as customer) {
        <section class="card" style="max-width: 720px">
          <h2>Данные профиля</h2>
          <dl class="kv">
            <dt>Создан</dt>
            <dd>{{ date(customer.createdAt) }}</dd>
            <dt>Обновлён</dt>
            <dd>{{ date(customer.updatedAt) }}</dd>
          </dl>
        </section>
      }
    </div>
  `,
})
export class AccountProfilePage implements OnInit {
  protected readonly session = inject(SessionService);
  private readonly router = inject(Router);

  protected readonly form = new FormGroup({
    email: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.email, Validators.maxLength(320)],
    }),
    name: new FormControl('', {
      nonNullable: true,
      validators: [Validators.maxLength(200)],
    }),
  });
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly success = signal<string | null>(null);

  protected readonly passwordForm = new FormGroup({
    currentPassword: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(72)],
    }),
    newPassword: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.minLength(6), Validators.maxLength(72)],
    }),
    confirmPassword: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(72)],
    }),
  });
  protected readonly passwordSaving = signal(false);
  protected readonly passwordError = signal<string | null>(null);
  protected readonly passwordSuccess = signal<string | null>(null);

  ngOnInit(): void {
    const customer = this.session.customer();
    if (customer) {
      this.form.patchValue({ email: customer.email, name: customer.name ?? '' });
    } else {
      this.session.refreshCustomer().subscribe((loaded) => {
        if (loaded) {
          this.form.patchValue({ email: loaded.email, name: loaded.name ?? '' });
        }
      });
    }
  }

  protected submit(): void {
    this.error.set(null);
    this.success.set(null);
    if (this.form.invalid || this.saving()) {
      this.form.markAllAsTouched();
      return;
    }
    this.saving.set(true);
    const raw = this.form.getRawValue();
    const name = raw.name.trim();
    this.session
      .updateProfile({ email: raw.email.trim(), name: name === '' ? null : name })
      .subscribe({
        next: (customer) => {
          this.saving.set(false);
          this.form.patchValue({ email: customer.email, name: customer.name ?? '' });
          this.success.set('Профиль сохранён.');
        },
        error: (exception: unknown) => {
          this.saving.set(false);
          this.error.set(errorMessage(exception));
        },
      });
  }

  protected submitPassword(): void {
    this.passwordError.set(null);
    this.passwordSuccess.set(null);
    if (this.passwordForm.invalid || this.passwordSaving()) {
      this.passwordForm.markAllAsTouched();
      return;
    }
    const raw = this.passwordForm.getRawValue();
    if (raw.newPassword !== raw.confirmPassword) {
      this.passwordError.set('Пароли не совпадают.');
      return;
    }
    this.passwordSaving.set(true);
    this.session
      .changePassword({
        currentPassword: raw.currentPassword,
        newPassword: raw.newPassword,
      })
      .subscribe({
        next: () => {
          this.passwordSaving.set(false);
          void this.router.navigate(['/login'], { queryParams: { passwordChanged: '1' } });
        },
        error: (exception: unknown) => {
          this.passwordSaving.set(false);
          this.passwordError.set(errorMessage(exception));
        },
      });
  }

  protected date(value: string): string {
    return formatDateTime(value);
  }
}
