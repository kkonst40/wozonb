import {
  HttpContextToken,
  HttpErrorResponse,
  HttpEvent,
  HttpInterceptorFn,
} from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, catchError, switchMap, throwError } from 'rxjs';

import { SessionService } from './session.service';

export const AUTH_RETRIED = new HttpContextToken<boolean>(() => false);

type AuthRole = 'customer' | 'seller';

export const authInterceptor: HttpInterceptorFn = (request, next) => {
  const session = inject(SessionService);
  const router = inject(Router);
  const role = roleForUrl(request.url);
  if (!role) {
    return next(request);
  }

  const token = session.accessTokenFor(role);
  const authorizedRequest = token
    ? request.clone({ setHeaders: { Authorization: `Bearer ${token}` } })
    : request;

  return next(authorizedRequest).pipe(
    catchError((error: unknown): Observable<HttpEvent<unknown>> => {
      if (
        !(error instanceof HttpErrorResponse) ||
        error.status !== 401 ||
        request.context.get(AUTH_RETRIED)
      ) {
        return throwError(() => error);
      }
      const refresh$: Observable<unknown> =
        role === 'seller' ? session.refreshSellerAccess() : session.refreshCustomerAccess();
      return refresh$.pipe(
        catchError((refreshError: unknown): Observable<never> => {
          expire(session, role);
          redirectToLogin(router, role);
          return throwError(() => refreshError);
        }),
        switchMap((): Observable<HttpEvent<unknown>> => {
          const newToken = session.accessTokenFor(role);
          if (!newToken) {
            expire(session, role);
            redirectToLogin(router, role);
            return throwError(() => error);
          }
          const retried = authorizedRequest.clone({
            setHeaders: { Authorization: `Bearer ${newToken}` },
            context: request.context.set(AUTH_RETRIED, true),
          });
          return next(retried);
        }),
      );
    }),
  );
};

function roleForUrl(url: string): AuthRole | null {
  if (!url.startsWith('/api/')) {
    return null;
  }
  if (
    url.startsWith('/api/admin/') ||
    url.startsWith('/api/auth/') ||
    url.startsWith('/api/seller/auth/') ||
    url.startsWith('/api/products')
  ) {
    return null;
  }
  if (url.startsWith('/api/seller/')) {
    return 'seller';
  }
  return 'customer';
}

function expire(session: SessionService, role: AuthRole): void {
  if (role === 'seller') {
    session.expireSeller();
  } else {
    session.expireCustomer();
  }
}

function redirectToLogin(router: Router, role: AuthRole): void {
  const currentUrl = router.url;
  if (role === 'customer' && currentUrl.startsWith('/account')) {
    void router.navigate(['/login'], { queryParams: { returnUrl: currentUrl } });
  } else if (
    role === 'seller' &&
    currentUrl.startsWith('/seller') &&
    !currentUrl.startsWith('/seller/login')
  ) {
    void router.navigate(['/seller/login'], { queryParams: { returnUrl: currentUrl } });
  }
}
