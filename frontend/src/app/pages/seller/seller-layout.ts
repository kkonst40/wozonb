import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { SessionService } from '../../core/session.service';

@Component({
  selector: 'app-seller-layout',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Кабинет продавца</h1>
        <p>
          @if (session.seller(); as seller) {
            @if (seller.logo) {
              <img class="avatar-sm square inline-avatar" [src]="seller.logo.thumbUrl" [alt]="seller.name" />
            }
            {{ seller.name }} · {{ seller.email }}
          } @else {
            Управление товарами, остатками и заказами продавца.
          }
        </p>
      </div>
      <button class="btn btn-secondary btn-sm" type="button" (click)="logout()">Выйти из кабинета</button>
    </div>

    <div class="admin-layout">
      <nav class="card-flat admin-nav" aria-label="Разделы кабинета продавца">
        <a class="nav-link" routerLink="/seller" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: true }">Обзор</a>
        <a class="nav-link" routerLink="/seller/products" routerLinkActive="active">Товары и остатки</a>
        <a class="nav-link" routerLink="/seller/orders" routerLinkActive="active">Заказы и выручка</a>
        <a class="nav-link" routerLink="/seller/profile" routerLinkActive="active">Профиль</a>
      </nav>

      <section>
        <router-outlet />
      </section>
    </div>
  `,
})
export class SellerLayout {
  protected readonly session = inject(SessionService);
  private readonly router = inject(Router);

  protected logout(): void {
    this.session.sellerLogout().subscribe({
      next: () => void this.router.navigateByUrl('/seller/login'),
      error: () => void this.router.navigateByUrl('/seller/login'),
    });
  }
}
