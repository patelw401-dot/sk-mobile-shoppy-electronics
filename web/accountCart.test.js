import test from 'node:test';
import assert from 'node:assert/strict';
import {openCart, commitForSession} from './src/accountCart.js';

const first = [{id:'vivo',quantity:1},{id:'melbon',quantity:1}];
const second = [{id:'reader',quantity:2}];
function device() {
  const data = new Map([['sk_mobile_cart', JSON.stringify(first)]]);
  const storage = () => ({getItem:k=>data.get(k),setItem:(k,v)=>data.set(k,v),removeItem:k=>data.delete(k)});
  return uid => openCart(uid,storage);
}

test('A → logout → B → A does not mix items, quantities or guest state', () => {
  const login = device();
  const a = login('A');
  assert.deepEqual(a.items, []);
  a.save(first);
  assert.deepEqual(login(null).items, []);
  const b = login('B');
  assert.deepEqual(b.items, []);
  b.save(second);
  assert.deepEqual(login('A').items, first);
  assert.deepEqual(login('B').items, second);
  b.save([]);
  assert.deepEqual(login('B').items, []);
  assert.deepEqual(login('A').items, first);
});

test('old checkout callbacks cannot clear another session or a new sign-in', () => {
  const login = device();
  const old = login('A');
  old.save(first);
  for (const account of ['B','A']) {
    const current = login(account);
    assert.equal(commitForSession(current,current,second),true);
    assert.equal(commitForSession(current,old,[]),false);
    assert.deepEqual(login(account).items, second);
  }
});

test('guest and inaccessible storage never fall back to the legacy cart', () => {
  const login = device();
  login(null).save(first);
  assert.deepEqual(login('guest').items, []);
  assert.deepEqual(login(null).items, []);
  assert.deepEqual(openCart('B',()=>{throw Error('blocked')}).items, []);
});
