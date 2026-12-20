const test = require('node:test');
const assert = require('node:assert/strict');
const { allowedDelivery } = require('./delivery');

test('Firebase fallback respects admin settings and never infers pickup', () => {
  for (const homeDelivery of [true, false]) for (const pickup of [true, false]) {
    const flags = {homeDelivery, pickup};
    assert.equal(Boolean(allowedDelivery(undefined, flags)), homeDelivery);
    assert.equal(Boolean(allowedDelivery('Express 2-Hour Delivery in Udgir', flags)), homeDelivery);
    assert.equal(Boolean(allowedDelivery('Store Pickup at SK', flags)), pickup);
    assert.equal(allowedDelivery('unknown', flags), null);
  }
});
