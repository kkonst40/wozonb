import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { Customer, Page } from '../../core/models/api.models';
import { AdminCustomersPage } from './admin-customers-page';

function customer(overrides: Partial<Customer> = {}): Customer {
  return {
    customerId: 'customer-1',
    email: 'anna@example.com',
    name: 'Анна',
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

function page(items: Customer[], totalPages = 1): Page<Customer> {
  return {
    items,
    page: 0,
    size: 10,
    totalElements: items.length,
    totalPages,
  };
}

describe('AdminCustomersPage', () => {
  let fixture: ComponentFixture<AdminCustomersPage>;
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [AdminCustomersPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AdminCustomersPage);
  });

  afterEach(() => {
    httpMock.verify();
    vi.restoreAllMocks();
  });

  function loadInitial(items: Customer[] = []): void {
    fixture.detectChanges();
    httpMock.expectOne('/api/admin/customers?page=0&size=10').flush(page(items));
    fixture.detectChanges();
  }

  function setInput(id: string, value: string): void {
    const element = fixture.nativeElement.querySelector(`#${id}`) as HTMLInputElement;
    element.value = value;
    element.dispatchEvent(new Event('input'));
  }

  function clickButton(label: string): void {
    const button = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find((item) =>
      item.textContent?.includes(label),
    );
    expect(button).toBeTruthy();
    button!.click();
    fixture.detectChanges();
  }

  it('creates a customer and reloads the list', () => {
    loadInitial();
    clickButton('Новый клиент');
    setInput('admin-customer-email', 'new@example.com');
    setInput('admin-customer-name', 'Новый клиент');
    setInput('admin-customer-password', 'secret1');
    fixture.detectChanges();
    clickButton('Создать клиента');

    const request = httpMock.expectOne('/api/admin/customers');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      email: 'new@example.com',
      name: 'Новый клиент',
      password: 'secret1',
    });
    const created = customer({ customerId: 'customer-2', email: 'new@example.com', name: 'Новый клиент' });
    request.flush(created);
    httpMock.expectOne('/api/admin/customers?page=0&size=10').flush(page([created]));
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Клиент создан.');
    expect(text).toContain('new@example.com');
  });

  it('shows validation errors and skips the request for an invalid create form', () => {
    loadInitial();
    clickButton('Новый клиент');
    clickButton('Создать клиента');

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Укажите корректный email');
    expect(text).toContain('Пароль должен быть от 6 до 72 символов');
    httpMock.expectNone('/api/admin/customers');
  });

  it('updates a customer in place', () => {
    loadInitial([customer()]);
    clickButton('Изменить');
    setInput('admin-edit-customer-name', 'Анна Смирнова');
    fixture.detectChanges();
    clickButton('Сохранить');

    const request = httpMock.expectOne('/api/admin/customers/customer-1');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ email: 'anna@example.com', name: 'Анна Смирнова' });
    request.flush(customer({ name: 'Анна Смирнова' }));
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Данные клиента сохранены.');
    expect(text).toContain('Анна Смирнова');
  });
});
