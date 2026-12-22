import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { errorMessage } from '../../core/api.utils';
import { SessionService } from '../../core/session.service';

@Component({
  selector: 'app-seller-login-page',
  imports: [ReactiveFormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="narrow">
      <div class="card auth-card">
        <h1>Вход для продавца</h1>

        @if (passwordChanged) {
          <div class="alert alert-success" style="margin-bottom: 12px">
            Пароль изменён. Все сессии отозваны — войдите с новым паролем.
          </div>
        }

        <form [formGroup]="form" (ngSubmit)="submit()">
          <div class="form-field">
            <label for="seller-login-email">Email продавца</label>
            <input
              id="seller-login-email"
              class="input"
              type="email"
              maxlength="320"
              formControlName="email"
              autocomplete="email"
            />
            @if (form.controls.email.touched && form.controls.email.invalid) {
              <span class="form-error">Укажите корректный email</span>
            }
          </div>
          <div class="form-field">
            <label for="seller-login-password">Пароль</label>
            <input
              id="seller-login-password"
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
            {{ submitting() ? 'Входим…' : 'Войти в кабинет продавца' }}
          </button>
        </form>

        <div class="auth-links">
          <a routerLink="/">← В витрину</a>
        </div>
      </div>
    </div>
  `,
})
export class SellerLoginPage {
  private readonly session = inject(SessionService);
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
  protected readonly passwordChanged = this.route.snapshot.queryParamMap.has('passwordChanged');

  protected submit(): void {
    this.error.set(null);
    if (this.form.invalid || this.submitting()) {
      this.form.markAllAsTouched();
      return;
    }
    this.submitting.set(true);
    const raw = this.form.getRawValue();
    this.session
      .sellerLogin({ email: raw.email.trim(), password: raw.password })
      .subscribe({
        next: () => {
          this.submitting.set(false);
          const returnUrl = this.route.snapshot.queryParamMap.get('returnUrl');
          void this.router.navigateByUrl(
            returnUrl && returnUrl.startsWith('/seller') ? returnUrl : '/seller',
          );
        },
        error: (exception: unknown) => {
          this.submitting.set(false);
          this.error.set(errorMessage(exception));
        },
      });
  }
}
