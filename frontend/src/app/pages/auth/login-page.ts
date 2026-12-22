import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { errorMessage } from '../../core/api.utils';
import { CartService } from '../../core/cart.service';
import { SessionService } from '../../core/session.service';

@Component({
  selector: 'app-login-page',
  imports: [ReactiveFormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="narrow">
      <div class="card auth-card">
        <h1>Вход</h1>

        @if (passwordChanged) {
          <div class="alert alert-success" style="margin-bottom: 12px">
            Пароль изменён. Все сессии отозваны — войдите с новым паролем.
          </div>
        }

        <form [formGroup]="form" (ngSubmit)="submit()">
          <div class="form-field">
            <label for="login-email">Email</label>
            <input id="login-email" class="input" type="email" formControlName="email" autocomplete="email" />
            @if (form.controls.email.touched && form.controls.email.invalid) {
              <span class="form-error">Укажите корректный email</span>
            }
          </div>
          <div class="form-field">
            <label for="login-password">Пароль</label>
            <input
              id="login-password"
              class="input"
              type="password"
              maxlength="72"
              formControlName="password"
              autocomplete="current-password"
            />
            @if (form.controls.password.touched && form.controls.password.invalid) {
              <span class="form-error">Введите пароль</span>
            }
          </div>

          @if (error()) {
            <div class="alert alert-error" style="margin-bottom: 12px">{{ error() }}</div>
          }

          <button class="btn" type="submit" [disabled]="submitting()">
            {{ submitting() ? 'Входим…' : 'Войти' }}
          </button>
        </form>

        <div class="auth-links">
          <span class="muted">Нет профиля?</span>
          <a [routerLink]="['/register']" [queryParams]="returnQueryParams">Зарегистрироваться</a>
        </div>
      </div>
    </div>
  `,
})
export class LoginPage {
  private readonly session = inject(SessionService);
  private readonly cart = inject(CartService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly form = new FormGroup({
    email: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.email, Validators.maxLength(320)],
    }),
    password: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(72)],
    }),
  });
  protected readonly submitting = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly returnQueryParams = this.queryParams();
  protected readonly passwordChanged = this.route.snapshot.queryParamMap.has('passwordChanged');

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
    this.session.login({ email: raw.email.trim(), password: raw.password }).subscribe({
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
