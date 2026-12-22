import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { forkJoin } from 'rxjs';

import { errorMessage, formatDateTime } from '../../core/api.utils';
import { Notification } from '../../core/models/api.models';
import { NotificationsService } from '../../core/notifications.service';
import {
  notificationStatusClass,
  notificationStatusLabel,
  notificationTypeLabel,
} from '../../core/status.utils';

@Component({
  selector: 'app-notifications-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-header">
      <div>
        <h1>Уведомления</h1>
        <p>Уведомления о заказах и оплате.</p>
      </div>
      <div class="row">
        <span class="badge badge-accent">Непрочитанных: {{ unreadCount() }}</span>
        <button
          class="btn btn-secondary btn-sm"
          type="button"
          [disabled]="markingAll() || unreadCount() === 0"
          (click)="markAllRead()"
        >
          {{ markingAll() ? 'Отмечаем…' : 'Отметить все прочитанными' }}
        </button>
      </div>
    </div>

    <div class="filters">
      <label class="row small" for="unread-only">
        <input id="unread-only" type="checkbox" [checked]="unreadOnly()" (change)="onUnreadChange($event)" />
        Только непрочитанные
      </label>
    </div>

    @if (error()) {
      <div class="alert alert-error" style="margin-bottom: 14px">
        <div class="row">
          <span>{{ error() }}</span>
          <button class="btn btn-secondary btn-sm" type="button" [disabled]="loading()" (click)="load(0)">
            Обновить
          </button>
        </div>
      </div>
    }
    @if (success()) {
      <div class="alert alert-success" style="margin-bottom: 14px">{{ success() }}</div>
    }

    @if (loading()) {
      <div class="skeleton">Загрузка уведомлений…</div>
    } @else if (notifications().length === 0 && !error()) {
      <div class="empty-state">
        {{ unreadOnly() ? 'Непрочитанных уведомлений нет.' : 'Уведомлений пока нет.' }}
      </div>
    } @else {
      <div class="list">
        @for (notification of notifications(); track notification.id) {
          <article class="notification-item" [class.unread]="!notification.readAt">
            <div class="row">
              <span class="badge badge-accent">{{ typeLabel(notification.type) }}</span>
              <span [class]="statusClass(notification.status)">
                {{ statusLabel(notification.status) }}
              </span>
              @if (!notification.readAt) {
                <span class="badge badge-warning">Непрочитано</span>
              } @else {
                <span class="muted small">Прочитано {{ date(notification.readAt) }}</span>
              }
              <span class="spacer"></span>
              <span class="muted small">{{ date(notification.createdAt) }}</span>
            </div>
            <h3 style="margin: 10px 0 0">{{ notification.subject }}</h3>
            <p class="notification-body">{{ notification.body }}</p>
            @if (!notification.readAt) {
              <div class="row" style="margin-top: 10px">
                <button
                  class="btn btn-secondary btn-sm"
                  type="button"
                  [disabled]="busyId() === notification.id"
                  (click)="markRead(notification)"
                >
                  {{ busyId() === notification.id ? 'Отмечаем…' : 'Отметить прочитанным' }}
                </button>
              </div>
            }
          </article>
        }
      </div>

      <div class="pagination">
        <button class="btn btn-secondary btn-sm" type="button" [disabled]="page() <= 0" (click)="load(page() - 1)">
          Назад
        </button>
        <span class="muted small">Страница {{ page() + 1 }} из {{ totalPages() || 1 }}</span>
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
export class NotificationsPage implements OnInit {
  private readonly notificationsService = inject(NotificationsService);

  protected readonly notifications = signal<Notification[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly success = signal<string | null>(null);
  protected readonly page = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly unreadOnly = signal(false);
  protected readonly unreadCount = signal(0);
  protected readonly busyId = signal<string | null>(null);
  protected readonly markingAll = signal(false);

  ngOnInit(): void {
    this.load(0);
  }

  protected load(page: number): void {
    this.loading.set(true);
    this.error.set(null);
    const unread = this.unreadOnly() ? true : undefined;
    forkJoin({
      list: this.notificationsService.list({ page, size: 10, unread }),
      unread: this.notificationsService.list({ page: 0, size: 1, unread: true }),
    }).subscribe({
      next: ({ list, unread }) => {
        this.page.set(list.page);
        this.totalPages.set(list.totalPages);
        this.unreadCount.set(unread.totalElements);
        if (list.items.length === 0 && list.totalPages > 0 && page > list.totalPages - 1) {
          this.load(list.totalPages - 1);
          return;
        }
        this.notifications.set(list.items);
        this.loading.set(false);
      },
      error: (exception: unknown) => {
        this.error.set(errorMessage(exception));
        this.loading.set(false);
      },
    });
  }

  protected onUnreadChange(event: Event): void {
    this.unreadOnly.set((event.target as HTMLInputElement).checked);
    this.load(0);
  }

  protected markRead(notification: Notification): void {
    if (this.busyId()) {
      return;
    }
    this.busyId.set(notification.id);
    this.error.set(null);
    this.success.set(null);
    this.notificationsService.markRead(notification.id).subscribe({
      next: () => {
        this.busyId.set(null);
        this.load(this.page());
      },
      error: (exception: unknown) => {
        this.busyId.set(null);
        this.error.set(errorMessage(exception));
      },
    });
  }

  protected markAllRead(): void {
    if (this.markingAll()) {
      return;
    }
    this.markingAll.set(true);
    this.error.set(null);
    this.success.set(null);
    this.notificationsService.markAllRead().subscribe({
      next: (result) => {
        this.markingAll.set(false);
        this.success.set(`Отмечено прочитанными: ${result.updated}.`);
        this.load(this.page());
      },
      error: (exception: unknown) => {
        this.markingAll.set(false);
        this.error.set(errorMessage(exception));
      },
    });
  }

  protected statusLabel(status: string): string {
    return notificationStatusLabel(status);
  }

  protected statusClass(status: string): string {
    return notificationStatusClass(status);
  }

  protected typeLabel(type: string): string {
    return notificationTypeLabel(type);
  }

  protected date(value: string): string {
    return formatDateTime(value);
  }
}

