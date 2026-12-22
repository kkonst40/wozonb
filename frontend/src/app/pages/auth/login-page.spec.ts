import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, Router, provideRouter } from '@angular/router';

import { SessionService } from '../../core/session.service';
import { LoginPage } from './login-page';

describe('LoginPage', () => {
  let fixture!: ComponentFixture<LoginPage>;
  let httpMock!: HttpTestingController;
  let session!: SessionService;

  async function setup(queryParams: Record<string, string> = {}): Promise<void> {
    localStorage.clear();
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [LoginPage],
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
    fixture = TestBed.createComponent(LoginPage);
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
    const passwordInput = fixture.nativeElement.querySelector('#login-password') as HTMLInputElement;
    expect(passwordInput.type).toBe('password');
    expect(passwordInput.getAttribute('maxlength')).toBe('72');

    setInput('login-email', 'buyer@example.com');
    fixture.detectChanges();
    clickSubmit();

    expect((fixture.nativeElement as HTMLElement).textContent ?? '').toContain('Введите пароль');
    httpMock.expectNone('/api/auth/login');
  });

  it('shows a password-changed notice when redirected after changing the password', async () => {
    await setup({ passwordChanged: '1' });

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Пароль изменён');
    expect(text).toContain('войдите с новым паролем');
  });

  it('submits email and password, stores the session and navigates to returnUrl', async () => {
    await setup({ returnUrl: '/account/orders' });
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    setInput('login-email', ' buyer@example.com ');
    setInput('login-password', 'secret1');
    fixture.detectChanges();
    clickSubmit();

    const request = httpMock.expectOne('/api/auth/login');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      email: 'buyer@example.com',
      password: 'secret1',
    });
    request.flush({
      accessToken: 'access-1',
      tokenType: 'Bearer',
      expiresIn: 900,
      customer: {
        customerId: 'customer-1',
        email: 'buyer@example.com',
        name: 'Test Buyer',
        createdAt: '2026-01-01T00:00:00Z',
        updatedAt: '2026-01-01T00:00:00Z',
      },
    });
    httpMock.expectOne('/api/cart').flush({
      items: [],
      totalQuantity: 0,
      totalAmount: 0,
      currency: null,
      updatedAt: null,
    });
    fixture.detectChanges();

    expect(session.accessTokenFor('customer')).toBe('access-1');
    expect(session.customer()?.email).toBe('buyer@example.com');
    expect(navigate).toHaveBeenCalledWith('/account/orders');
    expect((fixture.nativeElement as HTMLElement).textContent ?? '').not.toContain(
      'Пароль изменён',
    );
  });
});
