import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { Customer } from '../../core/models/api.models';
import { SessionService } from '../../core/session.service';
import { AccountProfilePage } from './account-profile-page';

function customer(overrides: Partial<Customer> = {}): Customer {
  return {
    customerId: 'customer-1',
    email: 'buyer@example.com',
    name: 'Test Buyer',
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

describe('AccountProfilePage', () => {
  let fixture!: ComponentFixture<AccountProfilePage>;
  let httpMock!: HttpTestingController;
  let session!: SessionService;
  let router!: Router;

  async function setup(): Promise<void> {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [AccountProfilePage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    session = TestBed.inject(SessionService);
    router = TestBed.inject(Router);
    session.login({ email: 'buyer@example.com', password: 'secret1' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      accessToken: 'access-1',
      tokenType: 'Bearer',
      expiresIn: 900,
      customer: customer(),
    });
    fixture = TestBed.createComponent(AccountProfilePage);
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

  function clickButton(label: string): void {
    const button = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
      (item) => item.textContent?.includes(label),
    );
    expect(button).toBeTruthy();
    button!.click();
    fixture.detectChanges();
  }

  it('shows an error and skips the HTTP call when the new passwords do not match', async () => {
    await setup();
    setInput('profile-current-password', 'oldpass1');
    setInput('profile-new-password', 'newpass1');
    setInput('profile-confirm-password', 'newpass2');
    fixture.detectChanges();
    clickButton('Сменить пароль');

    expect((fixture.nativeElement as HTMLElement).textContent ?? '').toContain(
      'Пароли не совпадают.',
    );
    httpMock.expectNone('/api/me/password');
  });

  it('validates new password length before calling the API', async () => {
    await setup();
    setInput('profile-current-password', 'oldpass1');
    setInput('profile-new-password', '12345');
    setInput('profile-confirm-password', '12345');
    fixture.detectChanges();
    clickButton('Сменить пароль');

    expect((fixture.nativeElement as HTMLElement).textContent ?? '').toContain(
      'Пароль должен быть от 6 до 72 символов',
    );
    httpMock.expectNone('/api/me/password');
  });

  it('PUTs the current and new password, clears the session and navigates to login', async () => {
    await setup();
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    setInput('profile-current-password', 'oldpass1');
    setInput('profile-new-password', 'newpass1');
    setInput('profile-confirm-password', 'newpass1');
    fixture.detectChanges();
    clickButton('Сменить пароль');

    const request = httpMock.expectOne('/api/me/password');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({
      currentPassword: 'oldpass1',
      newPassword: 'newpass1',
    });
    request.flush(null, { status: 204, statusText: 'No Content' });
    fixture.detectChanges();

    expect(session.accessTokenFor('customer')).toBeNull();
    expect(session.customer()).toBeNull();
    expect(session.customerLoaded()).toBe(true);
    expect(navigate).toHaveBeenCalledWith(['/login'], {
      queryParams: { passwordChanged: '1' },
    });
  });

  it('shows the server error and keeps the session when the current password is wrong', async () => {
    await setup();
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    setInput('profile-current-password', 'wrongpass');
    setInput('profile-new-password', 'newpass1');
    setInput('profile-confirm-password', 'newpass1');
    fixture.detectChanges();
    clickButton('Сменить пароль');

    httpMock.expectOne('/api/me/password').flush(
      { code: 'invalid_current_password', detail: 'Неверный текущий пароль' },
      { status: 400, statusText: 'Bad Request' },
    );
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent ?? '').toContain(
      'Неверный текущий пароль',
    );
    expect(session.accessTokenFor('customer')).toBe('access-1');
    expect(session.customer()).not.toBeNull();
    expect(navigate).not.toHaveBeenCalled();
  });
});
