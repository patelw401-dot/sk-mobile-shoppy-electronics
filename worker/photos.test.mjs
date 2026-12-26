import test from 'node:test';
import assert from 'node:assert/strict';
import {handlePhoto} from './photos.js';
import {photoFields} from '../web/src/photoStorage.js';

function bucket() {
  const data = new Map();
  return {data,head:k=>data.get(k),get:k=>data.get(k),put(k,b,opts){
    assert.equal(opts.onlyIf.etagDoesNotMatch,'*');
    assert.ok(!data.has(k));
    data.set(k,{body:b,size:b.length,httpMetadata:opts.httpMetadata,arrayBuffer:()=>b.buffer});
  }};
}
const env = () => ({PHOTOS:bucket(),ARCHIVE:bucket(),FIREBASE_PROJECT_ID:'gen-lang-client-0232823199'});
const owner = () => ({email_verified:true,email:'skmobileshoppyandelectronics@gmail.com'});
const origin = 'https://test.invalid';
const body = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=','base64');
const upload = (b=body, headers={}) => new Request(origin+'/photos',{method:'POST',headers:{'Content-Length':String(b.length),...headers},body:b});
test('storage keeps the cover once, preserves another first image and skips uploads when disabled', async()=>{
  assert.deepEqual(await photoFields([' a ','b','a','c'],''),{imageUrl:'a',images:['b','c']});
});
test('duplicate uploads yield one verified object per bucket and a working URL',async()=>{
  const e=env();
  const photo='data:image/png;base64,'+body.toString('base64');
  const send=(url,options)=>handlePhoto(upload(options.body),e,owner);
  const first=await photoFields([photo,photo],origin,()=> 'test',send);
  assert.deepEqual(await photoFields([photo],origin,()=> 'test',send),first);
  assert.equal(e.PHOTOS.data.size,1);
  assert.equal(e.ARCHIVE.data.size,1);
  const response=await handlePhoto(new Request(first.imageUrl),e);
  assert.deepEqual(Buffer.from(await response.arrayBuffer()),body);
});
test('authorization, staging guard, size, origin and type checks',async()=>{
  const e=env();
  assert.equal((await handlePhoto(upload(),e)).status,401);
  assert.equal((await handlePhoto(upload(),e,()=>({}))).status,403);
  assert.equal((await handlePhoto(upload(),{...e,FIREBASE_PROJECT_ID:'production'},owner)).status,503);
  assert.equal((await handlePhoto(upload(body,{Origin:origin}),e,owner)).status,403);
  assert.equal((await handlePhoto(upload(body,{'Content-Length':'900000'}),e,owner)).status,413);
  assert.equal((await handlePhoto(upload('text'),e,owner)).status,415);
  assert.equal(e.PHOTOS.data.size,0);
});
test('archive failure stops upload and client save',async()=>{
  const e=env(); e.ARCHIVE.get=()=>null;
  const response=await handlePhoto(upload(),e,owner);
  assert.equal(response.status,503); assert.equal(e.PHOTOS.data.size,0);
  await assert.rejects(photoFields(['data:image/png;base64,AAAA'],origin,()=>'',()=>response));
});
