import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, Router, provideRouter } from '@angular/router';

import { SessionService } from '../../core/session.service';
import { SellerLoginPage } from './seller-login-page';

describe('SellerLoginPage', () => {
  let fixture!: ComponentFixture<SellerLoginPage>;
  let httpMock!: HttpTestingController;
  let session!: SessionService;

  async function setup(queryParams: Record<string, string> = {}): Promise<void> {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [SellerLoginPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap(queryParams) } },
        },
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    session = TestBed.inject(SessionService);
    fixture = TestBed.createComponent(SellerLoginPage);
    fixture.detectChanges();
  }

  afterEach(() => {
    httpMock.verify();
    vi.restoreAllMocks();
  });

  function setInput(id: string, value: string): void {
    const element = fixture.nativeElement.querySelector(`#${id}`) as HTMLInputElement;
    element.value = value;
    element.dispatchEvent(new Event('input'));
  }

  function clickSubmit(): void {
    const button = fixture.nativeElement.querySelector('button[type=submit]') as HTMLButtonElement;
    button.click();
    fixture.detectChanges();
  }

  it('requires a password and shows a validation error without calling the API', async () => {
    await setup();
    const passwordInput = fixture.nativeElement.querySelector(
      '#seller-login-password',
    ) as HTMLInputElement;
    expect(passwordInput.type).toBe('password');
    expect(passwordInput.getAttribute('maxlength')).toBe('72');

    setInput('seller-login-email', 'seller@example.com');
    fixture.detectChanges();
    clickSubmit();

    expect((fixture.nativeElement as HTMLElement).textContent ?? '').toContain('Введите пароль');
    httpMock.expectNone('/api/seller/auth/login');
  });

  it('shows a password-changed notice when redirected after changing the password', async () => {
    await setup({ passwordChanged: '1' });

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Пароль изменён');
    expect(text).toContain('войдите с новым паролем');
  });

  it('submits seller credentials, stores the seller session and navigates to returnUrl', async () => {
    await setup({ returnUrl: '/seller/products' });
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    setInput('seller-login-email', ' seller@example.com ');
    setInput('seller-login-password', 'secret1');
    fixture.detectChanges();
    clickSubmit();

    const request = httpMock.expectOne('/api/seller/auth/login');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      email: 'seller@example.com',
      password: 'secret1',
    });
    request.flush({
      accessToken: 'seller-access-1',
      tokenType: 'Bearer',
      expiresIn: 900,
      seller: {
        sellerId: 'seller-1',
        name: 'Test Seller',
        email: 'seller@example.com',
        createdAt: '2026-01-01T00:00:00Z',
        updatedAt: '2026-01-01T00:00:00Z',
      },
    });
    fixture.detectChanges();

    expect(session.accessTokenFor('seller')).toBe('seller-access-1');
    expect(session.seller()?.email).toBe('seller@example.com');
    expect(navigate).toHaveBeenCalledWith('/seller/products');
  });
});
