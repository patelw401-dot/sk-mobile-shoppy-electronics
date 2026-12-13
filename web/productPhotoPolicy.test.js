import test from 'node:test';
import assert from 'node:assert/strict';
import { normalizeProductPhotos, productPhotosValid, appendProductPhotos } from './src/productPhotoPolicy.js';

test('product photo count and duplicate handling', () => {
  const photos = [1, 2, 3, 4].map(n => 'https://example.com/' + n + '.jpg');
  assert.equal(productPhotosValid([]), false);
  for (let n = 1; n <= 4; n++) assert.equal(productPhotosValid(photos.slice(0,n)), true);
  assert.equal(productPhotosValid([...photos,'https://example.com/5.jpg']), false);
  assert.throws(() => appendProductPhotos(photos,['https://example.com/5.jpg']));
  assert.deepEqual(appendProductPhotos(photos,[photos[0]]),photos);
  assert.deepEqual(normalizeProductPhotos([' a ', '', 'a','b']), ['a','b']);
});

test('product photo byte budget includes duplicate cover and spin photos', () => {
  const photos = [1,2,3,4].map(n => 'data:image/jpeg;base64,' + String(n).repeat(160000));
  assert.equal(productPhotosValid(photos), true);
  assert.equal(productPhotosValid(photos,['x'.repeat(100000)]), false);
  assert.equal(productPhotosValid(['x'.repeat(440000)]), false);
});
