import { normalizeProductPhotos } from './productPhotoPolicy.js';

export async function photoFields(input, origin, token, send = fetch) {
  const photos = normalizeProductPhotos(input);
  if (origin && !/^https:\/\/[a-z0-9-]+(?:\.[a-z0-9-]+)+$/.test(origin)) throw Error('Invalid photo endpoint');
  const saved = [];
  for (let photo of photos) {
    if (origin && /^data:image\/(jpeg|png|webp);base64,/i.test(photo)) {
      const body = Uint8Array.from(atob(photo.split(',')[1]), c => c.charCodeAt(0));
      const response = await send(origin + '/photos', {
        method:'POST', redirect:'error', body,
        headers:{Authorization:'Bearer ' + await token(), 'Content-Type':'application/octet-stream'}
      });
      if (!response.ok) throw Error('Photo upload failed. Product unchanged.');
      const {key} = await response.json();
      if (!/^[0-9a-f]{64}$/.test(key)) throw Error('Invalid photo key');
      photo = origin + '/photos/' + key;
    }
    saved.push(photo);
  }
  const [imageUrl = '', ...images] = normalizeProductPhotos(saved);
  return {imageUrl, images};
}
