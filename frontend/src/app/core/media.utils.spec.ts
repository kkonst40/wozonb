import { MediaImage } from './models/api.models';
import { imageUrl, primaryImage, validateImageFile } from './media.utils';

function image(overrides: Partial<MediaImage> = {}): MediaImage {
  return {
    id: 'media-1',
    primary: false,
    position: 0,
    originalUrl: '/api/media/media-1/original',
    largeUrl: '/api/media/media-1/large',
    mediumUrl: '/api/media/media-1/medium',
    thumbUrl: '/api/media/media-1/thumb',
    contentType: 'image/png',
    width: 800,
    height: 600,
    ...overrides,
  };
}

describe('media.utils', () => {
  it('selects the primary image or falls back to the first one', () => {
    const first = image({ id: 'first' });
    const second = image({ id: 'second', primary: true });
    expect(primaryImage([])).toBeNull();
    expect(primaryImage(undefined)).toBeNull();
    expect(primaryImage([first, second])?.id).toBe('second');
    expect(primaryImage([first])?.id).toBe('first');
    expect(imageUrl(second, 'thumb')).toBe('/api/media/media-1/thumb');
    expect(imageUrl(null, 'large')).toBeNull();
  });

  it('validates image type, size and empty files', () => {
    expect(validateImageFile(new File(['data'], 'photo.png', { type: 'image/png' }))).toBeNull();
    expect(validateImageFile(new File(['data'], 'photo.jpg', { type: 'image/jpeg' }))).toBeNull();
    expect(validateImageFile(new File(['data'], 'photo.webp', { type: 'image/webp' }))).toBeNull();
    expect(validateImageFile(new File(['data'], 'notes.txt', { type: 'text/plain' }))).toContain(
      'JPEG, PNG или WebP',
    );
    expect(validateImageFile(new File([], 'empty.png', { type: 'image/png' }))).toContain('пуст');
    const large = new File([new Uint8Array(5 * 1024 * 1024 + 1)], 'big.png', { type: 'image/png' });
    expect(validateImageFile(large)).toContain('5 МБ');
  });
});
