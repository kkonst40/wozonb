import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { APP_CONFIG } from './config';
import { compactParams } from './api.utils';
import { Notification, Page, ReadAllResponse } from './models/api.models';

export interface NotificationQuery {
  page?: number;
  size?: number;
  unread?: boolean;
  orderId?: string | null;
  type?: string | null;
  status?: string | null;
}

@Injectable({ providedIn: 'root' })
export class NotificationsService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${APP_CONFIG.apiBaseUrl}/notifications`;

  list(query: NotificationQuery = {}): Observable<Page<Notification>> {
    const params = compactParams({
      page: query.page ?? 0,
      size: query.size ?? 20,
      unread: query.unread,
      orderId: query.orderId,
      type: query.type,
      status: query.status,
    });
    return this.http.get<Page<Notification>>(this.baseUrl, { params });
  }

  get(notificationId: string): Observable<Notification> {
    return this.http.get<Notification>(`${this.baseUrl}/${notificationId}`);
  }

  markRead(notificationId: string): Observable<Notification> {
    return this.http.post<Notification>(`${this.baseUrl}/${notificationId}/read`, {});
  }

  markAllRead(): Observable<ReadAllResponse> {
    return this.http.post<ReadAllResponse>(`${this.baseUrl}/read-all`, {});
  }
}
