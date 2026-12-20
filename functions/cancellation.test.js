const test = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');

// Exercise the callable against an in-memory transaction, without Firebase credentials.
function cancellation(order, writes) {
  const db = {
    collection: () => ({doc: id => ({id})}),
    runTransaction: fn => fn({
      get: async () => ({exists: true, data: () => order}),
      getAll: async () => assert.fail('Blocked orders must not read stock'),
      set: (...args) => writes.push(args),
      update: (...args) => writes.push(args)
    })
  };
  class HttpsError extends Error {
    constructor(code, message) { super(message); this.code = code; }
  }
  const modules = {
    'firebase-admin/app': {initializeApp: () => ({})},
    'firebase-admin/firestore': {getFirestore: () => db, FieldValue: {arrayUnion: value => value}},
    'firebase-functions/v2/https': {onCall: fn => fn, HttpsError},
    './offerPricing': {}, './delivery': {}
  };
  const api = {};
  vm.runInNewContext(fs.readFileSync(require.resolve('./index'), 'utf8'), {
    exports: api, require: name => modules[name]
  });
  return api.cancelStoreOrder({auth: {uid: 'u', token: {}}, data: {orderId: order.id, status: 'Pending'}});
}

test('Firebase cancellation checks stored dispatch status before writing', async () => {
  for (const status of ['Shipped', 'Out for Delivery', 'Shipped / Out for Delivery']) {
    for (const marker of [{paymentGatewayRef: 'pay_1'}, {id: 'RZP-123'}, {paymentMethod: 'Razorpay Online'}]) {
      const writes = [];
      await assert.rejects(cancellation({id: 'o', customerId: 'u', status, stockDeducted: true, ...marker}, writes),
        {code: 'failed-precondition', message: /already shipped/});
      assert.equal(writes.length, 0);
    }
  }
});

test('COD cancellation keeps the existing account restriction', async () => {
  const writes = [];
  await cancellation({id: 'o', customerId: 'u', orderStatus: 'Shipped', paymentMethod: 'COD'}, writes);
  assert.equal(writes.length, 2);
  assert.equal(writes[1][1].status, 'Cancelled');
});
