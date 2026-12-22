import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

@Component({
  selector: 'app-account-layout',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Личный кабинет</h1>
        <p>Профиль, заказы, кошелёк и уведомления в одном месте.</p>
      </div>
    </div>

    <nav class="tabs" aria-label="Разделы личного кабинета">
      <a class="tab-link" routerLink="/account" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: true }">
        Обзор
      </a>
      <a class="tab-link" routerLink="/account/profile" routerLinkActive="active">Профиль</a>
      <a class="tab-link" routerLink="/account/orders" routerLinkActive="active">Заказы</a>
      <a class="tab-link" routerLink="/account/wallet" routerLinkActive="active">Кошелёк</a>
      <a class="tab-link" routerLink="/account/notifications" routerLinkActive="active">Уведомления</a>
    </nav>

    <router-outlet />
  `,
})
export class AccountLayout {}
