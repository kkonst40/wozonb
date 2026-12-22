import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { errorMessage } from '../../core/api.utils';
import { CartService } from '../../core/cart.service';
import { SessionService } from '../../core/session.service';

@Component({
  selector: 'app-register-page',
  imports: [ReactiveFormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="narrow">
      <div class="card auth-card">
        <h1>Регистрация</h1>

        <form [formGroup]="form" (ngSubmit)="submit()">
          <div class="form-field">
            <label for="register-email">Email</label>
            <input id="register-email" class="input" type="email" maxlength="320" formControlName="email" autocomplete="email" />
            @if (form.controls.email.touched && form.controls.email.invalid) {
              <span class="form-error">Укажите корректный email</span>
            }
          </div>
          <div class="form-field">
            <label for="register-name">Имя (необязательно)</label>
            <input id="register-name" class="input" type="text" maxlength="200" formControlName="name" autocomplete="name" />
            @if (form.controls.name.touched && form.controls.name.invalid) {
              <span class="form-error">Имя не должно превышать 200 символов</span>
            }
          </div>
          <div class="form-field">
            <label for="register-password">Пароль</label>
            <input
              id="register-password"
              class="input"
              type="password"
              maxlength="72"
              formControlName="password"
              autocomplete="new-password"
            />
            @if (form.controls.password.touched && form.controls.password.invalid) {
              <span class="form-error">Пароль должен быть от 6 до 72 символов</span>
            }
          </div>

          @if (error()) {
            <div class="alert alert-error" style="margin-bottom: 12px">{{ error() }}</div>
          }

          <button class="btn" type="submit" [disabled]="submitting()">
            {{ submitting() ? 'Создаём профиль…' : 'Создать профиль' }}
          </button>
        </form>

        <div class="auth-links">
          <span class="muted">Уже есть профиль?</span>
          <a [routerLink]="['/login']" [queryParams]="returnQueryParams">Войти</a>
        </div>
      </div>
    </div>
  `,
})
export class RegisterPage {
  private readonly session = inject(SessionService);
  private readonly cart = inject(CartService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly form = new FormGroup({
    email: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.email, Validators.maxLength(320)],
    }),
    name: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(200)] }),
    password: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.minLength(6), Validators.maxLength(72)],
    }),
  });
  protected readonly submitting = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly returnQueryParams = this.queryParams();

  private queryParams(): Record<string, string> {
    const returnUrl = this.route.snapshot.queryParamMap.get('returnUrl');
    return returnUrl ? { returnUrl } : {};
  }

  protected submit(): void {
    this.error.set(null);
    if (this.form.invalid || this.submitting()) {
      this.form.markAllAsTouched();
      return;
    }
    this.submitting.set(true);
    const raw = this.form.getRawValue();
    this.session
      .register({ email: raw.email.trim(), name: raw.name.trim() || null, password: raw.password })
      .subscribe({
        next: () => {
          this.submitting.set(false);
          this.cart.syncSession();
          const returnUrl = this.route.snapshot.queryParamMap.get('returnUrl');
          void this.router.navigateByUrl(returnUrl && returnUrl.startsWith('/') ? returnUrl : '/');
        },
        error: (exception: unknown) => {
          this.submitting.set(false);
          this.error.set(errorMessage(exception));
        },
      });
  }
}
