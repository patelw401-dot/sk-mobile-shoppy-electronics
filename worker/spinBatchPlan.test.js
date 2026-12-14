import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createSpinBatchPlan } from './spinBatchPlan.js';

test('each possible premium position has exactly one premium and 99 normal slots', () => {
  for (let slot = 0; slot < 100; slot++) {
    const plan = createSpinBatchPlan(max => max === 100 ? slot : slot % 6);
    assert.equal(plan.length, 100);
    assert.equal(plan[slot], 0);
    assert.equal(plan.filter(x => x === 0).length, 1);
    assert.equal(plan.filter(x => x >= 1 && x <= 6).length, 99);
    assert.ok(Object.isFrozen(plan));
  }
});
test('reject invalid random values', () => {
  for (const invalid of [-1, 100, 0.5, NaN]) assert.throws(() => createSpinBatchPlan(() => invalid));
});
