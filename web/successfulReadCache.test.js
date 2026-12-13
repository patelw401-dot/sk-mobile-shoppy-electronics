import test from 'node:test';
import assert from 'node:assert/strict';
import { createSuccessfulReadCache } from './src/successfulReadCache.js';

test('deduplicates concurrent requests and expires confirmed values', async () => {
  let time = 0, calls = 0;
  const cache = createSuccessfulReadCache({ ttlMs: 120000, now: () => time });
  const load = async () => ({ success: true, data: [++calls] });
  const [a, b] = await Promise.all([cache.read(load), cache.read(load)]);
  assert.equal(calls, 1);
  assert.deepEqual(a,b);
  time = 119999;
  assert.deepEqual(await cache.read(load), a);
  time = 120000;
  assert.deepEqual((await cache.read(load)).data, [2]);
});

test('does not cache failed reads and accepts confirmed empty results', async () => {
  let calls = 0;
  const cache = createSuccessfulReadCache({ ttlMs: 120000 });
  const load = async () => (++calls === 1 ? { success: false } : { success: true, data: [] });
  assert.equal((await cache.read(load)).success, false);
  assert.deepEqual((await cache.read(load)).data, []);
  await cache.read(load);
  assert.equal(calls, 2);
});

test('invalidation discards old in-flight results after a category write', async () => {
  const cache = createSuccessfulReadCache({ ttlMs: 120000 });
  let finish;
  const old = cache.read(() => new Promise(resolve => { finish = resolve; }));
  await Promise.resolve();
  cache.invalidate();
  const fresh = { success: true, data: ['new'] };
  assert.deepEqual(await cache.read(async () => fresh), fresh);
  finish({ success: true, data: ['old'] });
  await old;
  assert.deepEqual(await cache.read(() => { throw Error('unexpected fetch'); }), fresh);
});
