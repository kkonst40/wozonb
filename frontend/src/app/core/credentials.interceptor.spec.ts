import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { credentialsInterceptor } from './credentials.interceptor';

describe('credentialsInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([credentialsInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('enables cookies on public, auth refresh and protected requests', () => {
    http.get('/api/products').subscribe();
    const products = httpMock.expectOne('/api/products');
    expect(products.request.withCredentials).toBe(true);
    products.flush({ items: [] });

    http.post('/api/auth/refresh', {}).subscribe();
    const refresh = httpMock.expectOne('/api/auth/refresh');
    expect(refresh.request.withCredentials).toBe(true);
    refresh.flush({});

    http.get('/api/me').subscribe();
    const me = httpMock.expectOne('/api/me');
    expect(me.request.withCredentials).toBe(true);
    me.flush({});
  });
});
