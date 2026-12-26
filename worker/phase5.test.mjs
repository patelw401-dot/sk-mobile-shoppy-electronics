import test from 'node:test';
import assert from 'node:assert/strict';
import {mkdtempSync,rmSync,writeFileSync,readdirSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {handlePhoto} from './photos.js';
import {archive,restore} from '../tools/photoArchive.mjs';
import {watchPages} from '../web/src/cataloguePages.js';
import {reviewGroups} from '../web/src/reviewGroups.js';
import {photoFields} from '../web/src/photoStorage.js';

function bucket() {
  const data = new Map();
  return {data,head:k=>data.get(k),get:k=>data.get(k),put(k,b,opts){
    assert.equal(opts.onlyIf.etagDoesNotMatch,'*');
    assert.ok(!data.has(k));
    data.set(k,{body:b,size:b.length,httpMetadata:opts.httpMetadata,arrayBuffer:()=>b.buffer});
  }};
}
const env = () => ({PHOTOS:bucket(),ARCHIVE:bucket(),FIREBASE_PROJECT_ID:'sk-mobile-staging'});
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
test('old fields round trip without overwrite, corruption fails closed',()=>{
  const root=mkdtempSync(join(tmpdir(),'archive-')), dir=join(root,'photos');
  try {
    const rows=[{id:'p',imageUrl:'data:image/png;base64,AAAA',images:['legacy','legacy'],spinImages:['ref']}];
    const hash=archive(rows,dir);
    assert.deepEqual(restore(dir,hash),rows);
    assert.throws(()=>archive(rows,dir));
    assert.throws(()=>restore(dir,'bad'));
    writeFileSync(join(dir,readdirSync(dir).find(f=>f!=='manifest.json')),'bad');
    assert.throws(()=>restore(dir,hash));
  } finally {rmSync(root,{recursive:true});}
});
test('live pagination, moving boundary, empty last page, failure and unsubscribe',()=>{
  const calls=[], output=[];
  const stop=watchPages((cursor,size,send,fail)=>{
    const entry={cursor,send:s=>send([...s].map(id=>({id}))),fail};
    calls.push(entry);return ()=>entry.closed=true;
  },2,docs=>output.push(docs.map(d=>d.id).join('')),()=>output.push('failed'));
  calls[0].send('ab'); assert.equal(calls[1].cursor,'b'); assert.deepEqual(output,[]);
  calls[1].send('cd'); calls[2].send(''); assert.deepEqual(output,['abcd']);
  calls[0].send('bc'); assert.ok(calls[1].closed && calls[2].closed);
  calls[1].send('xx'); calls[3].send('d'); assert.deepEqual(output,['abcd','bcd']);
  calls[3].fail(); stop(); assert.ok(calls.every(c=>c.closed)); assert.equal(output.at(-1),'failed');
});
test('review cards share batches and unmount removes listeners',async()=>{
  let stops=0; const calls=[];
  const register=reviewGroups(ids=>{calls.push(ids);return ()=>stops++;},()=>{});
  const wait=()=>new Promise(resolve=>setTimeout(resolve,55));
  const off=Array.from({length:21},(_,i)=>register(String(i)));off.push(register('0'));
  await wait();assert.deepEqual(calls.map(c=>c.length),[20,1]);
  const extra=register('extra');await wait();assert.equal(calls.length,3);
  off.forEach(fn=>fn());extra();await wait();assert.equal(stops,3);
});

import {bannerImages} from '../web/src/bannerImages.js';
test('banner remounts share one read per ID, failures retry, and cached images expire', async () => {
  let time=0, calls=0;
  const read=bannerImages(async id => { calls++; return id; }, () => time);
  assert.deepEqual(await Promise.all([read('a'),read('a'),read('b')]), ['a','a','b']);
  await read('a'); assert.equal(calls,2);
  time=60000; await read('a'); assert.equal(calls,3);
  await read(''); await read(''); assert.equal(calls,5);
  const retry=bannerImages(async () => { if (++calls===6) throw Error('offline'); return 'ok'; });
  await assert.rejects(retry('x')); assert.equal(await retry('x'),'ok');
});
test('a different object key prevents saving the wrong photo', async () => {
  const image='data:image/png;base64,'+body.toString('base64');
  await assert.rejects(photoFields([image],origin,()=> 'test',async()=>Response.json({key:'0'.repeat(64)})),/verification failed/);
});
test('catalogue boundaries retain every product, including the last item', () => {
  for (const n of [0,39,40,41,125]) {
    const rows=Array.from({length:n},(_,i)=>({id:String(i+1)}));
    let result, calls=0, stops=0;
    const stop=watchPages((cursor,size,send)=>{
      calls++;
      const start=Number(cursor);
      send(rows.slice(start,start+size));
      return ()=>stops++;
    },40,docs=>result=docs,assert.fail);
    assert.deepEqual(result,rows);
    assert.equal(calls,Math.floor(n/40)+1);
    stop();assert.equal(stops,calls);
  }
});
