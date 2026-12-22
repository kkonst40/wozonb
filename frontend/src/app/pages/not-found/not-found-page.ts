import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-not-found-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="narrow">
      <div class="card empty-state">
        <h1>404</h1>
        <p>Страница не найдена.</p>
        <a class="btn" routerLink="/">Вернуться в каталог</a>
      </div>
    </div>
  `,
})
export class NotFoundPage {}
