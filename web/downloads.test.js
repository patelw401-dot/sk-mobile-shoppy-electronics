import test from 'node:test';
import assert from 'node:assert/strict';
import {recordDownload} from './src/downloads.js';

test('both buttons share one daily ID, retry failed counts and rotate at midnight IST',async t=>{
  const saved=new Map(),calls=[];
  const original=Object.getOwnPropertyDescriptor(globalThis,'localStorage');
  Object.defineProperty(globalThis,'localStorage',{configurable:true,value:{getItem:k=>saved.get(k),setItem:(k,v)=>saved.set(k,v)}});
  t.after(()=>{if(original) Object.defineProperty(globalThis,'localStorage',original); else delete globalThis.localStorage;});
  t.mock.method(globalThis,'fetch',async(url,options)=>{
    calls.push(options);
    return {ok:calls.length>1};
  });
  const before=Date.parse('2026-12-31T18:29:59Z');
  for(const ts of [before,before,before,before+1000]) {
    recordDownload(ts);
    await new Promise(resolve=>setImmediate(resolve));
  }
  assert.equal(calls.length,3);
  assert.equal(calls[0].body,calls[1].body);
  assert.notEqual(calls[1].body,calls[2].body);
  assert.equal(calls[0].keepalive,true);
  assert.equal(calls[0].credentials,'omit');
});
