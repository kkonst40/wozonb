import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, forkJoin, of } from 'rxjs';

import {
  errorMessage,
  formatDateTime,
  newIdempotencyKey,
  toApiErrorInfo,
} from '../../core/api.utils';
import { AdminService } from '../../core/admin.service';
import { AdminProduct, AdminProductStock, Seller } from '../../core/models/api.models';
import { ProductImagesEditor } from '../../shared/product-images-editor';

@Component({
  selector: 'app-admin-product-form-page',
  imports: [ReactiveFormsModule, RouterLink, ProductImagesEditor],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="row" style="margin-bottom: 14px">
      <a class="btn btn-ghost btn-sm" routerLink="/admin/products">← К товарам</a>
    </div>

    <div class="page-header">
      <div>
        <h1>{{ isEdit() ? 'Товар ' + (product()?.sku || '') : 'Новый товар' }}</h1>
        <p>
          @if (isEdit()) {
            Редактирование товара и остатков.
          } @else {
            Заполните карточку нового товара.
          }
        </p>
      </div>
      @if (isEdit() && product(); as current) {
        <div class="row">
          @if (current.active) {
            <span class="badge badge-success">Активен</span>
          } @else {
            <span class="badge badge-danger">Неактивен</span>
          }
        </div>
      }
    </div>

    @if (error()) {
      <div class="alert alert-error" style="margin-bottom: 14px">{{ error() }}</div>
    }
    @if (success()) {
      <div class="alert alert-success" style="margin-bottom: 14px">{{ success() }}</div>
    }

    @if (loading()) {
      <div class="skeleton">Загружаем товар…</div>
    } @else if (!isEdit() || product()) {
      <div class="stack">
        <section class="card">
          <h2>Карточка товара</h2>
          <form [formGroup]="form" (ngSubmit)="save()">
            @if (!isEdit()) {
              <div class="form-field">
                <label for="admin-product-seller">Продавец</label>
                <select id="admin-product-seller" class="select" formControlName="sellerId">
                  <option value="">Выберите продавца</option>
                  @for (seller of sellers(); track seller.sellerId) {
                    <option [value]="seller.sellerId">{{ seller.name }} — {{ seller.email }}</option>
                  }
                </select>
                @if (form.controls.sellerId.touched && form.controls.sellerId.invalid) {
                  <span class="form-error">Выберите продавца</span>
                }
                @if (sellersError()) {
                  <span class="form-error">{{ sellersError() }}</span>
                }
              </div>
            }

            <div class="form-grid">
              <div class="form-field">
                <label for="admin-product-sku">Артикул</label>
                <input
                  id="admin-product-sku"
                  class="input"
                  type="text"
                  formControlName="sku"
                  [readonly]="isEdit()"
                  placeholder="Например, COFFEE-01"
                />
                @if (form.controls.sku.touched && form.controls.sku.invalid) {
                  <span class="form-error">Артикул: заглавные A-Z, цифры, _ и -, начинается с буквы или цифры</span>
                }
                @if (isEdit()) {
                  <span class="muted small">Артикул нельзя изменить после создания.</span>
                }
              </div>

              <div class="form-field">
                <label for="admin-product-name">Название</label>
                <input id="admin-product-name" class="input" type="text" formControlName="name" />
                @if (form.controls.name.touched && form.controls.name.invalid) {
                  <span class="form-error">Укажите название (до 255 символов)</span>
                }
              </div>

              <div class="form-field">
                <label for="admin-product-price">Цена</label>
                <input
                  id="admin-product-price"
                  class="input"
                  type="number"
                  min="0.01"
                  step="0.01"
                  formControlName="unitPrice"
                />
                @if (form.controls.unitPrice.touched && form.controls.unitPrice.invalid) {
                  <span class="form-error">Укажите цену</span>
                }
              </div>

              <div class="form-field">
                <label for="admin-product-currency">Валюта</label>
                <input
                  id="admin-product-currency"
                  class="input"
                  type="text"
                  maxlength="3"
                  formControlName="currency"
                />
                @if (form.controls.currency.touched && form.controls.currency.invalid) {
                  <span class="form-error">Три заглавные буквы, например USD</span>
                }
              </div>
            </div>

            <div class="form-field">
              <label for="admin-product-description">Описание</label>
              <textarea
                id="admin-product-description"
                class="input"
                rows="3"
                formControlName="description"
              ></textarea>
              @if (form.controls.description.touched && form.controls.description.invalid) {
                <span class="form-error">Описание не должно превышать 2000 символов</span>
              }
            </div>

            <div class="form-grid">
              <div class="form-field">
                <label for="admin-product-low-stock">Порог низкого остатка</label>
                <input
                  id="admin-product-low-stock"
                  class="input"
                  type="number"
                  min="0"
                  step="1"
                  formControlName="lowStockThreshold"
                  placeholder="Не задан"
                />
                <span class="muted small">Оставьте пустым, если контроль низкого остатка не нужен.</span>
              </div>

              @if (!isEdit()) {
                <div class="form-field">
                  <label for="admin-product-initial">Начальный остаток</label>
                  <input
                    id="admin-product-initial"
                    class="input"
                    type="number"
                    min="0"
                    step="1"
                    formControlName="initialQuantity"
                  />
                </div>
              }
            </div>

            <label class="row small" for="admin-product-active" style="margin-bottom: 14px">
              <input id="admin-product-active" type="checkbox" formControlName="active" />
              Активен — доступен покупателям для заказа
            </label>

            <div class="row">
              <button class="btn" type="submit" [disabled]="saving()">
                {{ saving() ? 'Сохраняем…' : isEdit() ? 'Сохранить изменения' : 'Создать товар' }}
              </button>
              @if (isEdit() && product()) {
                <button class="btn btn-secondary" type="button" [disabled]="saving()" (click)="toggleActive()">
                  {{ product()!.active ? 'Деактивировать' : 'Восстановить' }}
                </button>
              }
              @if (isEdit() && product() && !confirmDelete()) {
                <button
                  class="btn btn-danger-outline"
                  type="button"
                  [disabled]="saving() || stockBusy() || deleting()"
                  (click)="askDelete()"
                >
                  Удалить товар
                </button>
              }
            </div>

            @if (confirmDelete()) {
              <div class="alert alert-error stack" style="margin-top: 12px">
                <div>Удалить товар? Он перестанет показываться покупателям.</div>
                <div class="row">
                  <button class="btn btn-danger btn-sm" type="button" [disabled]="deleting()" (click)="deleteProduct()">
                    {{ deleting() ? 'Удаляем…' : 'Удалить товар' }}
                  </button>
                  <button class="btn btn-secondary btn-sm" type="button" [disabled]="deleting()" (click)="cancelDelete()">
                    Отмена
                  </button>
                </div>
              </div>
            }
          </form>
        </section>

        @if (isEdit() && product(); as current) {
          <app-product-images-editor mode="admin" [productId]="current.id" />

          <section class="card">
            <h2>Сведения о товаре</h2>
            <dl class="kv">
              <dt>Продавец</dt>
              <dd>{{ sellerName() }}</dd>
              <dt>Доступно сейчас</dt>
              <dd>{{ current.availableQuantity }} шт.</dd>
              <dt>Создан</dt>
              <dd>{{ date(current.createdAt) }}</dd>
              <dt>Обновлён</dt>
              <dd>{{ date(current.updatedAt) }}</dd>
            </dl>
          </section>
        }

        @if (isEdit() && stock(); as stockData) {
          <section class="card stack">
            <h2>Остаток и склад</h2>
            <dl class="kv">
              <dt>На складе</dt>
              <dd>{{ stockData.onHand }}</dd>
              <dt>Зарезервировано</dt>
              <dd>{{ stockData.reserved }}</dd>
              <dt>Доступно</dt>
              <dd>{{ stockData.available }}</dd>
              <dt>Порог низкого остатка</dt>
              <dd>{{ stockData.lowStockThreshold ?? '—' }}</dd>
              <dt>Низкий остаток</dt>
              <dd>
                @if (stockData.lowStock) {
                  <span class="badge badge-warning">Да</span>
                } @else {
                  <span class="badge badge-success">Нет</span>
                }
              </dd>
              <dt>Обновлён</dt>
              <dd>{{ date(stockData.updatedAt) }}</dd>
            </dl>

            <div class="card-flat">
              <h3>Переучёт остатка</h3>
              <p class="muted small">Укажите фактическое количество товара на складе.</p>
              <div class="row">
                <div class="form-field" style="margin: 0; min-width: 160px">
                  <label for="admin-stock-on-hand">Новый остаток</label>
                  <input
                    id="admin-stock-on-hand"
                    class="input"
                    type="number"
                    min="0"
                    step="1"
                    [value]="stockOnHand()"
                    (input)="onStockOnHandInput($event)"
                  />
                </div>
                <div class="form-field grow" style="margin: 0; min-width: 220px">
                  <label for="admin-stock-take-reason">Причина переучёта</label>
                  <input
                    id="admin-stock-take-reason"
                    class="input"
                    type="text"
                    maxlength="500"
                    placeholder="Например, инвентаризация"
                    [value]="stockTakeReason()"
                    (input)="onStockTakeReasonInput($event)"
                  />
                </div>
                <button class="btn" type="button" [disabled]="stockBusy()" (click)="saveStockTake()">
                  {{ stockBusy() ? 'Сохраняем…' : 'Установить остаток' }}
                </button>
              </div>
            </div>

            <div class="card-flat">
              <h3>Корректировка остатка</h3>
              <p class="muted small">Укажите изменение количества и причину.</p>
              <div class="form-grid">
                <div class="form-field">
                  <label for="admin-adjust-type">Тип операции</label>
                  <select
                    id="admin-adjust-type"
                    class="select"
                    [value]="stockType()"
                    (change)="onStockTypeChange($event)"
                  >
                    <option value="RESTOCK">Приход</option>
                    <option value="CORRECTION">Корректировка</option>
                    <option value="RETURN">Возврат</option>
                    <option value="DAMAGE">Списание / порча</option>
                  </select>
                </div>
                <div class="form-field">
                  <label for="admin-adjust-delta">Изменение количества</label>
                  <input
                    id="admin-adjust-delta"
                    class="input"
                    type="number"
                    step="1"
                    [value]="stockDelta()"
                    (input)="onStockDeltaInput($event)"
                  />
                </div>
              </div>
              <div class="form-field">
                <label for="admin-adjust-reason">Причина</label>
                <input
                  id="admin-adjust-reason"
                  class="input"
                  type="text"
                  maxlength="500"
                  placeholder="Например, плановая поставка"
                  [value]="stockReason()"
                  (input)="onStockReasonInput($event)"
                />
              </div>
              <button class="btn" type="button" [disabled]="stockBusy()" (click)="submitAdjustment()">
                {{ stockBusy() ? 'Применяем…' : 'Выполнить корректировку' }}
              </button>
            </div>
          </section>
        }
      </div>
    }
  `,
})
export class AdminProductFormPage implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly admin = inject(AdminService);

  protected readonly product = signal<AdminProduct | null>(null);
  protected readonly sellers = signal<Seller[]>([]);
  protected readonly sellersError = signal<string | null>(null);
  protected readonly stock = signal<AdminProductStock | null>(null);
  protected readonly loading = signal(false);
  protected readonly saving = signal(false);
  protected readonly stockBusy = signal(false);
  protected readonly deleting = signal(false);
  protected readonly confirmDelete = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly success = signal<string | null>(null);
  protected readonly stockOnHand = signal('');
  protected readonly stockTakeReason = signal('');
  protected readonly stockType = signal('RESTOCK');
  protected readonly stockDelta = signal('');
  protected readonly stockReason = signal('');
  private productId: string | null = null;
  private adjustKey: string | null = null;

  protected readonly form = new FormGroup({
    sellerId: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required],
    }),
    sku: new FormControl('', {
      nonNullable: true,
      validators: [
        Validators.required,
        Validators.maxLength(64),
        Validators.pattern(/^[A-Z0-9][A-Z0-9_-]{1,63}$/),
      ],
    }),
    name: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(255)],
    }),
    description: new FormControl('', {
      nonNullable: true,
      validators: [Validators.maxLength(2000)],
    }),
    unitPrice: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required],
    }),
    currency: new FormControl('USD', {
      nonNullable: true,
      validators: [Validators.required, Validators.pattern(/^[A-Z]{3}$/)],
    }),
    active: new FormControl(true, { nonNullable: true }),
    initialQuantity: new FormControl('0', { nonNullable: true }),
    lowStockThreshold: new FormControl('', { nonNullable: true }),
  });

  ngOnInit(): void {
    this.admin
      .listAllSellers()
      .pipe(
        catchError(() => {
          this.sellersError.set('Не удалось загрузить список продавцов.');
          return of([]);
        }),
      )
      .subscribe((sellers) => this.sellers.set(sellers));
    this.productId = this.route.snapshot.paramMap.get('productId');
    if (this.isEdit()) {
      this.loadProduct(this.productId!);
    }
  }

  protected isEdit(): boolean {
    return this.productId !== null;
  }

  protected loadProduct(productId: string): void {
    this.loading.set(true);
    this.error.set(null);
    forkJoin({
      product: this.admin.getProduct(productId),
      stock: this.admin.getStock(productId),
    }).subscribe({
      next: ({ product, stock }) => {
        this.product.set(product);
        this.applyStock(stock);
        this.patchForm(product);
        this.stockOnHand.set(String(stock.onHand));
        this.loading.set(false);
      },
      error: (exception: unknown) => {
        this.error.set(errorMessage(exception));
        this.loading.set(false);
      },
    });
  }

  protected save(): void {
    if (this.saving()) {
      return;
    }
    this.error.set(null);
    this.success.set(null);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const raw = this.form.getRawValue();
    const name = raw.name.trim();
    if (!name) {
      this.error.set('Укажите название товара.');
      return;
    }
    const unitPrice = this.parsePrice(raw.unitPrice);
    if (unitPrice === null) {
      this.error.set('Цена должна быть больше 0 и содержать не больше 2 знаков после запятой.');
      return;
    }
    const lowStockThreshold = this.parseOptionalCount(raw.lowStockThreshold);
    if (lowStockThreshold === undefined) {
      this.error.set('Порог низкого остатка должен быть целым неотрицательным числом или пустым.');
      return;
    }
    const currency = raw.currency.trim().toUpperCase();
    const description = raw.description.trim();
    const baseBody: Record<string, unknown> = {
      name,
      description: description === '' ? null : description,
      unitPrice,
      currency,
      active: raw.active,
      lowStockThreshold,
    };

    this.saving.set(true);
    this.error.set(null);
    this.success.set(null);

    if (this.isEdit()) {
      const current = this.product();
      if (!current) {
        this.saving.set(false);
        return;
      }
      this.admin.updateProduct(current.id, { ...baseBody, version: current.version }).subscribe({
        next: (updated) => {
          this.saving.set(false);
          this.applyProduct(updated);
          this.success.set('Товар сохранён.');
        },
        error: (exception: unknown) => {
          this.saving.set(false);
          this.error.set(errorMessage(exception));
          if (toApiErrorInfo(exception).status === 409) {
            this.refreshAfterConflict(current.id);
          }
        },
      });
      return;
    }

    const sku = raw.sku.trim();
    const sellerId = raw.sellerId.trim();
    if (!sellerId) {
      this.saving.set(false);
      this.form.markAllAsTouched();
      return;
    }
    const initialQuantity = this.parseCount(raw.initialQuantity);
    if (initialQuantity === null) {
      this.error.set('Начальный остаток должен быть целым неотрицательным числом.');
      this.saving.set(false);
      return;
    }
    this.admin.createProduct({ ...baseBody, sku, sellerId, initialQuantity }).subscribe({
      next: (created) => {
        this.saving.set(false);
        this.success.set('Товар создан.');
        void this.router.navigate(['/admin/products', created.id]);
      },
      error: (exception: unknown) => {
        this.saving.set(false);
        this.error.set(errorMessage(exception));
      },
    });
  }

  protected toggleActive(): void {
    const current = this.product();
    if (!current || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    this.success.set(null);
    this.admin
      .updateProduct(current.id, {
        name: current.name,
        description: current.description,
        unitPrice: current.unitPrice,
        currency: current.currency,
        active: !current.active,
        lowStockThreshold: current.lowStockThreshold,
        version: current.version,
      })
      .subscribe({
        next: (updated) => {
          this.saving.set(false);
          this.applyProduct(updated, false);
          this.form.controls.active.setValue(updated.active);
          this.success.set(
            updated.active ? 'Товар восстановлен и доступен покупателям.' : 'Товар деактивирован.',
          );
        },
        error: (exception: unknown) => {
          this.saving.set(false);
          this.error.set(errorMessage(exception));
          if (toApiErrorInfo(exception).status === 409) {
            this.refreshAfterConflict(current.id);
          }
        },
      });
  }

  protected askDelete(): void {
    this.error.set(null);
    this.success.set(null);
    this.confirmDelete.set(true);
  }

  protected cancelDelete(): void {
    this.confirmDelete.set(false);
  }

  protected deleteProduct(): void {
    const current = this.product();
    if (!current || this.deleting()) {
      return;
    }
    this.deleting.set(true);
    this.error.set(null);
    this.admin.deleteProduct(current.id).subscribe({
      next: () => {
        this.deleting.set(false);
        void this.router.navigate(['/admin/products']);
      },
      error: (exception: unknown) => {
        this.deleting.set(false);
        this.error.set(errorMessage(exception));
      },
    });
  }

  protected onStockOnHandInput(event: Event): void {
    this.stockOnHand.set((event.target as HTMLInputElement).value);
  }

  protected onStockTakeReasonInput(event: Event): void {
    this.stockTakeReason.set((event.target as HTMLInputElement).value);
  }

  protected onStockTypeChange(event: Event): void {
    this.stockType.set((event.target as HTMLSelectElement).value);
    this.adjustKey = null;
  }

  protected onStockDeltaInput(event: Event): void {
    this.stockDelta.set((event.target as HTMLInputElement).value);
    this.adjustKey = null;
  }

  protected onStockReasonInput(event: Event): void {
    this.stockReason.set((event.target as HTMLInputElement).value);
    this.adjustKey = null;
  }

  protected saveStockTake(): void {
    const current = this.product();
    const currentStock = this.stock();
    if (!current || !currentStock || this.stockBusy()) {
      return;
    }
    this.error.set(null);
    this.success.set(null);
    const onHand = this.parseOptionalCount(this.stockOnHand());
    if (onHand === null || onHand === undefined) {
      this.error.set('Остаток должен быть целым неотрицательным числом.');
      return;
    }
    const reason = this.stockTakeReason().trim();
    if (!reason) {
      this.error.set('Укажите причину переучёта.');
      return;
    }
    this.stockBusy.set(true);
    this.admin.setStock(current.id, { onHand, reason, stockVersion: currentStock.stockVersion }).subscribe({
      next: (updated) => {
        this.stockBusy.set(false);
        this.applyStock(updated);
        this.stockOnHand.set(String(updated.onHand));
        this.stockTakeReason.set('');
        this.success.set('Остаток обновлён.');
      },
      error: (exception: unknown) => {
        this.stockBusy.set(false);
        this.error.set(errorMessage(exception));
        if (toApiErrorInfo(exception).status === 409) {
          this.refreshAfterConflict(current.id);
        }
      },
    });
  }

  protected submitAdjustment(): void {
    const current = this.product();
    if (!current || this.stockBusy()) {
      return;
    }
    this.error.set(null);
    this.success.set(null);
    const delta = this.parseDelta(this.stockDelta());
    if (delta === null) {
      this.error.set('Изменение количества должно быть целым числом, не равным нулю.');
      return;
    }
    const reason = this.stockReason().trim();
    if (!reason) {
      this.error.set('Укажите причину корректировки.');
      return;
    }
    if (!this.adjustKey) {
      this.adjustKey = newIdempotencyKey('adjust');
    }
    const key = this.adjustKey;
    this.stockBusy.set(true);
    this.admin.adjustStock(current.id, { delta, type: this.stockType(), reason }, key).subscribe({
      next: (updated) => {
        this.stockBusy.set(false);
        this.applyStock(updated);
        this.stockOnHand.set(String(updated.onHand));
        this.adjustKey = null;
        this.stockDelta.set('');
        this.stockReason.set('');
        this.success.set('Корректировка остатка выполнена.');
      },
      error: (exception: unknown) => {
        this.stockBusy.set(false);
        this.error.set(errorMessage(exception));
        if (toApiErrorInfo(exception).status === 409) {
          this.refreshAfterConflict(current.id);
        }
      },
    });
  }

  protected sellerName(): string {
    const current = this.product();
    if (!current) {
      return '—';
    }
    return this.sellers().find((seller) => seller.sellerId === current.sellerId)?.name ?? '—';
  }

  private applyProduct(product: AdminProduct, patchForm = true): void {
    this.product.set(product);
    if (patchForm) {
      this.patchForm(product);
    }
    this.stock.update((current) =>
      current
        ? {
            ...current,
            available: product.availableQuantity,
            lowStock: product.lowStock,
            lowStockThreshold: product.lowStockThreshold,
          }
        : current,
    );
  }

  private refreshAfterConflict(productId: string): void {
    forkJoin({
      product: this.admin.getProduct(productId),
      stock: this.admin.getStock(productId),
    }).subscribe({
      next: ({ product, stock }) => {
        this.product.set(product);
        this.applyStock(stock);
      },
      error: () => {
        // Keep the conflict error; the user can reload the page if refresh also fails.
      },
    });
  }

  private applyStock(stock: AdminProductStock): void {
    this.stock.set(stock);
    this.product.update((current) =>
      current
        ? {
            ...current,
            availableQuantity: stock.available,
            lowStock: stock.lowStock,
            lowStockThreshold: stock.lowStockThreshold,
            stockVersion: stock.stockVersion,
            updatedAt: stock.updatedAt,
          }
        : current,
    );
  }

  private patchForm(product: AdminProduct): void {
    this.form.patchValue({
      sellerId: product.sellerId,
      sku: product.sku,
      name: product.name,
      description: product.description ?? '',
      unitPrice: String(product.unitPrice),
      currency: product.currency,
      active: product.active,
      lowStockThreshold: product.lowStockThreshold === null ? '' : String(product.lowStockThreshold),
    });
  }

  private parsePrice(raw: unknown): number | null {
    const text = String(raw ?? '').trim().replace(',', '.');
    if (!/^\d+(\.\d{1,2})?$/.test(text)) {
      return null;
    }
    const value = Number(text);
    return Number.isFinite(value) && value > 0 ? value : null;
  }

  private parseCount(raw: unknown): number | null {
    const text = String(raw ?? '').trim();
    if (!/^\d+$/.test(text)) {
      return null;
    }
    const value = Number(text);
    return Number.isSafeInteger(value) ? value : null;
  }

  /** Returns null for a blank optional value, undefined for invalid input. */
  private parseOptionalCount(raw: unknown): number | null | undefined {
    const text = String(raw ?? '').trim();
    if (text === '') {
      return null;
    }
    const value = this.parseCount(text);
    return value === null ? undefined : value;
  }

  private parseDelta(raw: unknown): number | null {
    const text = String(raw ?? '').trim();
    if (!/^-?\d+$/.test(text)) {
      return null;
    }
    const value = Number(text);
    return Number.isSafeInteger(value) && value !== 0 ? value : null;
  }

  protected date(value: string): string {
    return formatDateTime(value);
  }
}
