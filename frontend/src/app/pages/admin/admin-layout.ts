import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { SessionService } from '../../core/session.service';

@Component({
  selector: 'app-admin-layout',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Админка</h1>
        <p>Управление товарами, заказами, платежами и пользователями.</p>
      </div>
      <button class="btn btn-secondary btn-sm" type="button" (click)="logout()">Выйти из админки</button>
    </div>

    <div class="admin-layout">
      <nav class="card-flat admin-nav" aria-label="Разделы админки">
        <a class="nav-link" routerLink="/admin" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: true }">Обзор</a>
        <a class="nav-link" routerLink="/admin/products" routerLinkActive="active">Товары и склад</a>
        <a class="nav-link" routerLink="/admin/orders" routerLinkActive="active">Заказы</a>
        <a class="nav-link" routerLink="/admin/payments" routerLinkActive="active">Платежи</a>
        <a class="nav-link" routerLink="/admin/payment-conflicts" routerLinkActive="active">Конфликты платежей</a>
        <a class="nav-link" routerLink="/admin/notifications" routerLinkActive="active">Уведомления</a>
        <a class="nav-link" routerLink="/admin/banners" routerLinkActive="active">Баннеры</a>
        <a class="nav-link" routerLink="/admin/customers" routerLinkActive="active">Клиенты</a>
        <a class="nav-link" routerLink="/admin/sellers" routerLinkActive="active">Продавцы</a>
      </nav>

      <section>
        <router-outlet />
      </section>
    </div>
  `,
})
export class AdminLayout {
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);

  protected logout(): void {
    this.session.adminLogout().subscribe({
      next: () => void this.router.navigateByUrl('/admin/login'),
      error: () => void this.router.navigateByUrl('/admin/login'),
    });
  }
}
