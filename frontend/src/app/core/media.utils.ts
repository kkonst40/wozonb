import { MediaImage } from './models/api.models';

export type MediaVariant = 'original' | 'large' | 'medium' | 'thumb';

export const MAX_IMAGE_BYTES = 5 * 1024 * 1024;
export const ALLOWED_IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/webp'];

export function primaryImage(images: MediaImage[] | null | undefined): MediaImage | null {
  if (!images || images.length === 0) {
    return null;
  }
  return images.find((image) => image.primary) ?? images[0];
}

export function imageUrl(
  image: MediaImage | null | undefined,
  variant: MediaVariant,
): string | null {
  if (!image) {
    return null;
  }
  switch (variant) {
    case 'original':
      return image.originalUrl;
    case 'large':
      return image.largeUrl;
    case 'medium':
      return image.mediumUrl;
    case 'thumb':
      return image.thumbUrl;
  }
}

export function validateImageFile(file: File): string | null {
  const type = file.type.toLowerCase();
  const looksLikeImage = type === '' || ALLOWED_IMAGE_TYPES.includes(type);
  if (!looksLikeImage) {
    return 'Можно загрузить только изображение JPEG, PNG или WebP.';
  }
  if (file.size > MAX_IMAGE_BYTES) {
    return 'Размер изображения не должен превышать 5 МБ.';
  }
  if (file.size === 0) {
    return 'Файл изображения пуст.';
  }
  return null;
}
