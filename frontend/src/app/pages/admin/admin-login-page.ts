import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { errorMessage } from '../../core/api.utils';
import { SessionService } from '../../core/session.service';

@Component({
  selector: 'app-admin-login-page',
  imports: [ReactiveFormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="narrow">
      <div class="card auth-card">
        <h1>Вход в админку</h1>

        <form [formGroup]="form" (ngSubmit)="submit()">
          <div class="form-field">
            <label for="admin-token">Код доступа</label>
            <input id="admin-token" class="input" type="password" formControlName="token" autocomplete="off" />
            @if (form.controls.token.touched && form.controls.token.invalid) {
              <span class="form-error">Введите код доступа</span>
            }
          </div>

          @if (error()) {
            <div class="alert alert-error" style="margin-bottom: 12px">{{ error() }}</div>
          }

          <button class="btn" type="submit" [disabled]="submitting()">
            {{ submitting() ? 'Проверяем…' : 'Войти' }}
          </button>
        </form>

        <div class="auth-links">
          <a routerLink="/">← В витрину</a>
        </div>
      </div>
    </div>
  `,
})
export class AdminLoginPage {
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly form = new FormGroup({
    token: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
  });
  protected readonly submitting = signal(false);
  protected readonly error = signal<string | null>(null);

  protected submit(): void {
    this.error.set(null);
    if (this.form.invalid || this.submitting()) {
      this.form.markAllAsTouched();
      return;
    }
    this.submitting.set(true);
    this.session.adminLogin(this.form.controls.token.value.trim()).subscribe({
      next: () => {
        this.submitting.set(false);
        const returnUrl = this.route.snapshot.queryParamMap.get('returnUrl');
        void this.router.navigateByUrl(
          returnUrl && returnUrl.startsWith('/admin') ? returnUrl : '/admin',
        );
      },
      error: (exception: unknown) => {
        this.submitting.set(false);
        this.error.set(errorMessage(exception));
      },
    });
  }
}
