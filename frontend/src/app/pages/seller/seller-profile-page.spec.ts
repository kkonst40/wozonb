import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { Seller } from '../../core/models/api.models';
import { SessionService } from '../../core/session.service';
import { SellerProfilePage } from './seller-profile-page';

function seller(overrides: Partial<Seller> = {}): Seller {
  return {
    sellerId: 'seller-1',
    name: 'Test Seller',
    email: 'seller@example.com',
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

describe('SellerProfilePage', () => {
  let fixture!: ComponentFixture<SellerProfilePage>;
  let httpMock!: HttpTestingController;
  let session!: SessionService;
  let router!: Router;

  async function setup(): Promise<void> {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [SellerProfilePage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    session = TestBed.inject(SessionService);
    router = TestBed.inject(Router);
    session.sellerLogin({ email: 'seller@example.com', password: 'secret1' }).subscribe();
    httpMock.expectOne('/api/seller/auth/login').flush({
      accessToken: 'seller-access-1',
      tokenType: 'Bearer',
      expiresIn: 900,
      seller: seller(),
    });
    fixture = TestBed.createComponent(SellerProfilePage);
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
    setInput('seller-current-password', 'oldpass1');
    setInput('seller-new-password', 'newpass1');
    setInput('seller-confirm-password', 'newpass2');
    fixture.detectChanges();
    clickButton('Сменить пароль');

    expect((fixture.nativeElement as HTMLElement).textContent ?? '').toContain(
      'Пароли не совпадают.',
    );
    httpMock.expectNone('/api/seller/me/password');
  });

  it('PUTs the current and new password, clears the session and navigates to seller login', async () => {
    await setup();
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    setInput('seller-current-password', 'oldpass1');
    setInput('seller-new-password', 'newpass1');
    setInput('seller-confirm-password', 'newpass1');
    fixture.detectChanges();
    clickButton('Сменить пароль');

    const request = httpMock.expectOne('/api/seller/me/password');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({
      currentPassword: 'oldpass1',
      newPassword: 'newpass1',
    });
    request.flush(null, { status: 204, statusText: 'No Content' });
    fixture.detectChanges();

    expect(session.accessTokenFor('seller')).toBeNull();
    expect(session.seller()).toBeNull();
    expect(session.sellerLoaded()).toBe(true);
    expect(navigate).toHaveBeenCalledWith(['/seller/login'], {
      queryParams: { passwordChanged: '1' },
    });
  });

  it('shows the server error and keeps the session when the current password is wrong', async () => {
    await setup();
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    setInput('seller-current-password', 'wrongpass');
    setInput('seller-new-password', 'newpass1');
    setInput('seller-confirm-password', 'newpass1');
    fixture.detectChanges();
    clickButton('Сменить пароль');

    httpMock.expectOne('/api/seller/me/password').flush(
      { code: 'invalid_current_password', detail: 'Неверный текущий пароль' },
      { status: 400, statusText: 'Bad Request' },
    );
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent ?? '').toContain(
      'Неверный текущий пароль',
    );
    expect(session.accessTokenFor('seller')).toBe('seller-access-1');
    expect(session.seller()).not.toBeNull();
    expect(navigate).not.toHaveBeenCalled();
  });
});
