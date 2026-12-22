import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { MediaImage } from '../core/models/api.models';
import { ProductImagesEditor } from './product-images-editor';

function image(id: string, primary: boolean, position: number): MediaImage {
  return {
    id,
    primary,
    position,
    originalUrl: `/api/media/${id}/original`,
    largeUrl: `/api/media/${id}/large`,
    mediumUrl: `/api/media/${id}/medium`,
    thumbUrl: `/api/media/${id}/thumb`,
    contentType: 'image/png',
    width: 800,
    height: 600,
  };
}

describe('ProductImagesEditor', () => {
  let fixture: ComponentFixture<ProductImagesEditor>;
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ProductImagesEditor],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ProductImagesEditor);
    fixture.componentRef.setInput('mode', 'seller');
    fixture.componentRef.setInput('productId', 'product-1');
    fixture.detectChanges();
  });

  afterEach(() => {
    httpMock.verify();
  });

  function clickButton(label: string): void {
    const button = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find((item) =>
      item.textContent?.includes(label),
    );
    expect(button).toBeTruthy();
    button!.click();
    fixture.detectChanges();
  }

  it('reorders images and makes the selected image primary', () => {
    const first = image('one', true, 0);
    const second = image('two', false, 1);
    httpMock.expectOne('/api/seller/products/product-1/images').flush([first, second]);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('2 из 10');

    clickButton('Сделать главным');
    const reorder = httpMock.expectOne('/api/seller/products/product-1/images/order');
    expect(reorder.request.method).toBe('PUT');
    expect(reorder.request.body).toEqual({ mediaIds: ['two', 'one'] });
    reorder.flush([image('two', true, 0), image('one', false, 1)]);
    fixture.detectChanges();

    const thumbnails = [...fixture.nativeElement.querySelectorAll('.image-editor-item img')] as HTMLImageElement[];
    expect(thumbnails.map((img) => img.getAttribute('src'))).toEqual([
      '/api/media/two/thumb',
      '/api/media/one/thumb',
    ]);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Главное');
  });

  it('deletes an image and reloads the remaining ones', () => {
    const first = image('one', true, 0);
    const second = image('two', false, 1);
    httpMock.expectOne('/api/seller/products/product-1/images').flush([first, second]);
    fixture.detectChanges();

    clickButton('Удалить');
    const remove = httpMock.expectOne('/api/seller/products/product-1/images/one');
    expect(remove.request.method).toBe('DELETE');
    remove.flush(null, { status: 204, statusText: 'No Content' });
    httpMock.expectOne('/api/seller/products/product-1/images').flush([second]);
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Фото удалено.');
    expect(text).toContain('1 из 10');
  });
});
