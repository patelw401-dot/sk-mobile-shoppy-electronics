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

import { resolveOrderItemImage } from './src/orderItemImage.js';

test('order thumbnail falls back to exact catalog ID for omitted and truncated photos', () => {
 const inline='data:image/jpeg;base64,'+'A'.repeat(32544);
 const products=[{id:'wrong',name:'Cable',imageUrl:'https://example.com/wrong.jpg'},{id:'p',name:'Cable',images:[inline]}];
 for(const imageUrl of ['',inline.slice(0,2000),null]) {
  assert.equal(resolveOrderItemImage({id:'p',name:'Cable',imageUrl},products),inline);
 }
 assert.equal(resolveOrderItemImage({id:'deleted',name:'Cable',imageUrl:''},products),'');
 assert.equal(resolveOrderItemImage({name:'Cable'},products),'');
 assert.equal(resolveOrderItemImage({name:'Cable'},[products[1]]),inline);
 assert.equal(resolveOrderItemImage({id:'p',imageUrl:'javascript:bad'},products),inline);
});

test('order thumbnails preserve full snapshot photos and safely handle missing catalog',()=>{
 const url='https://example.com/snapshot.jpg?token=a%2Fb';
 const inline='data:image/jpeg;base64,AAAA';
 assert.equal(resolveOrderItemImage({id:'p',imageUrl:url},[{id:'p',imageUrl:'https://example.com/new.jpg'}]),url);
 assert.equal(resolveOrderItemImage({imageUrl:inline},[]),inline);
 assert.equal(resolveOrderItemImage({imageUrl:'data:image/jpeg;base64,AAA'},[]),'');
 assert.equal(resolveOrderItemImage({id:'p'},[]),'');
 assert.equal(resolveOrderItemImage({imageUrl:123},[]),'');
});
