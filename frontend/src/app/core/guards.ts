import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { map } from 'rxjs';

import { SessionService } from './session.service';

export const customerGuard: CanActivateFn = (_route, state) => {
  const session = inject(SessionService);
  const router = inject(Router);
  return session
    .ensureCustomer()
    .pipe(map((authenticated) => (authenticated ? true : router.createUrlTree(['/login'], {
      queryParams: { returnUrl: state.url },
    }))));
};

export const adminGuard: CanActivateFn = (_route, state) => {
  const session = inject(SessionService);
  const router = inject(Router);
  return session
    .ensureAdmin()
    .pipe(map((authenticated) => (authenticated ? true : router.createUrlTree(['/admin/login'], {
      queryParams: { returnUrl: state.url },
    }))));
};

export const sellerGuard: CanActivateFn = (_route, state) => {
  const session = inject(SessionService);
  const router = inject(Router);
  return session
    .ensureSeller()
    .pipe(map((authenticated) => (authenticated ? true : router.createUrlTree(['/seller/login'], {
      queryParams: { returnUrl: state.url },
    }))));
};
