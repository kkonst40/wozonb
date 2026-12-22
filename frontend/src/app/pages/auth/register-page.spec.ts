import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { SessionService } from '../../core/session.service';
import { RegisterPage } from './register-page';

describe('RegisterPage', () => {
  let fixture: ComponentFixture<RegisterPage>;
  let httpMock: HttpTestingController;
  let session: SessionService;

  beforeEach(async () => {
    localStorage.clear();
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [RegisterPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    session = TestBed.inject(SessionService);
    fixture = TestBed.createComponent(RegisterPage);
    fixture.detectChanges();
  });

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

  it('shows a validation error instead of silently blocking an overlong name', () => {
    setInput('register-email', 'valid@example.com');
    setInput('register-name', 'x'.repeat(201));
    fixture.detectChanges();

    clickSubmit();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Имя не должно превышать 200 символов');
  });

  it('limits the name input to 200 characters', () => {
    const input = fixture.nativeElement.querySelector('#register-name') as HTMLInputElement;
    expect(input.getAttribute('maxlength')).toBe('200');
  });

  it('requires a password between 6 and 72 characters without calling the API', () => {
    const passwordInput = fixture.nativeElement.querySelector(
      '#register-password',
    ) as HTMLInputElement;
    expect(passwordInput.type).toBe('password');
    expect(passwordInput.getAttribute('maxlength')).toBe('72');

    setInput('register-email', 'valid@example.com');
    fixture.detectChanges();
    clickSubmit();
    expect((fixture.nativeElement as HTMLElement).textContent ?? '').toContain(
      'Пароль должен быть от 6 до 72 символов',
    );
    httpMock.expectNone('/api/auth/register');

    setInput('register-password', '12345');
    fixture.detectChanges();
    clickSubmit();
    expect((fixture.nativeElement as HTMLElement).textContent ?? '').toContain(
      'Пароль должен быть от 6 до 72 символов',
    );
    httpMock.expectNone('/api/auth/register');

    setInput('register-password', 'x'.repeat(73));
    fixture.detectChanges();
    clickSubmit();
    expect((fixture.nativeElement as HTMLElement).textContent ?? '').toContain(
      'Пароль должен быть от 6 до 72 символов',
    );
    httpMock.expectNone('/api/auth/register');
  });

  it('submits email, name and password, stores the session and navigates home', () => {
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    setInput('register-email', 'new@example.com');
    setInput('register-name', '  Alice  ');
    setInput('register-password', 'secret1');
    fixture.detectChanges();
    clickSubmit();

    const request = httpMock.expectOne('/api/auth/register');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      email: 'new@example.com',
      name: 'Alice',
      password: 'secret1',
    });
    request.flush({
      accessToken: 'access-1',
      tokenType: 'Bearer',
      expiresIn: 900,
      customer: {
        customerId: 'customer-1',
        email: 'new@example.com',
        name: 'Alice',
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
    expect(session.customer()?.email).toBe('new@example.com');
    expect(navigate).toHaveBeenCalledWith('/');
  });
});
