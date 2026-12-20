import test from 'node:test';
import assert from 'node:assert/strict';
import { deliveryChoices } from './src/deliveryChoices.js';

test('checkout only lists currently enabled methods', () => {
  const options = (homeDeliveryAvailable, pickupAvailable) =>
    deliveryChoices({ shopName: 'SK', homeDeliveryAvailable, pickupAvailable });
  const home = ['Standard Free Delivery in Udgir', 'Express 2-Hour Delivery in Udgir'];
  const pickup = 'Store Pickup at SK';
  assert.deepEqual(options(), [...home, pickup]);
  assert.deepEqual(options(true, true), [...home, pickup]);
  assert.deepEqual(options(true, false), home);
  assert.deepEqual(options(false, true), [pickup]);
  assert.deepEqual(options(false, false), []);
  assert.equal(options('false', true).includes(home[0]), false);
});
