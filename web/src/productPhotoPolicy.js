export const MAX_PRODUCT_PHOTOS = 4;
export const normalizeProductPhotos = photos => [...new Set(photos.filter(v => typeof v === 'string').map(v => v.trim()).filter(Boolean))];
export function productPhotosValid(photos, spin = []) {
  const list = normalizeProductPhotos(photos);
  return list.length >= 1 && list.length <= MAX_PRODUCT_PHOTOS &&
    [...list, list[0], ...spin].reduce((n, s) => n + new TextEncoder().encode(s).length, 0) <= 850000;
}
export function appendProductPhotos(current, added) {
  const list = normalizeProductPhotos([...current, ...added]);
  if (list.length > MAX_PRODUCT_PHOTOS) throw Error('Maximum 4 product photos.');
  return list;
}
export async function prepareProductPhoto(file) {
  if (!file.type.startsWith('image/') || file.size > 25 * 1024 * 1024) throw Error('Choose an image under 25 MB.');
  const url = URL.createObjectURL(file);
  try {
    const img = new Image();
    img.src = url;
    await img.decode();
    const canvas = document.createElement('canvas');
    const ctx = canvas.getContext('2d');
    if (!ctx || !img.naturalWidth || !img.naturalHeight) throw Error('Unable to decode image.');
    let scale = Math.min(1, 1100 / Math.max(img.naturalWidth, img.naturalHeight));
    while (true) {
      canvas.width = Math.max(1, Math.round(img.naturalWidth * scale));
      canvas.height = Math.max(1, Math.round(img.naturalHeight * scale));
      ctx.fillStyle = '#fff';
      ctx.fillRect(0, 0, canvas.width, canvas.height);
      ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
      for (const quality of [0.85, 0.80, 0.75, 0.70]) {
        const data = canvas.toDataURL('image/jpeg', quality);
        if (data.startsWith('data:image/jpeg;base64,') && data.length <= 160023) return data;
      }
      if (Math.max(canvas.width, canvas.height) <= 480) throw Error('Photo too large; choose another clear image.');
      scale *= 0.85;
    }
  } finally { URL.revokeObjectURL(url); }
}
