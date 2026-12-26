const { randomUUID } = require('node:crypto');
const assert = require('node:assert/strict');
const { test } = require('node:test');
const { getFirestore } = require('firebase-admin/firestore');

if (!process.env.FIRESTORE_EMULATOR_HOST) throw new Error('Run against the Firestore emulator.');
process.env.GCLOUD_PROJECT = 'demo-no-project';
const { createStoreOrder, cancelStoreOrder } = require('./index');
const db = getFirestore('ai-studio-android-skmobile-a123a057-9048-4d09-88d8-cfb38e18df87');

test('catalog pricing, last-unit stock, idempotent order creation and cancellation', async () => {
  const productId = randomUUID();
  const product = db.collection('products').doc(productId);
  const uid = randomUUID();
  const orderIds = [randomUUID(), randomUUID()];
  await product.set({ name: 'Test accessory', price: 499, stock: 1, inStock: true, imageUrl: 'data:image/jpeg;base64,' + 'A'.repeat(32544) });
  try {
    const orderData = orderId => ({
      orderId, customerName: 'Test customer', phone: '9999999999', address: 'Udgir',
      total: 499, paymentStatus: 'Paid', items: [{ id: productId, quantity: 1, price: 1, expectedPrice: 499 }]
    });
    const request = orderId => ({ auth: { uid, token: {} }, data: orderData(orderId) });
    const block = db.collection('customerBlocks').doc(uid);
    await block.set({blockedAt: 1});
    try {
      await assert.rejects(createStoreOrder.run(request(orderIds[0])), {code:'permission-denied'});
    } finally { await block.delete(); }
    for (const total of [1, 599, '499', null]) {
      const stale = request(orderIds[0]);
      stale.data.total = total;
      await assert.rejects(createStoreOrder.run(stale), {code: 'failed-precondition'});
    }
    const staleLine = request(orderIds[0]);
    staleLine.data.items[0].expectedPrice = 399;
    await assert.rejects(createStoreOrder.run(staleLine), {code: 'failed-precondition'});
    assert.equal((await product.get()).get('stock'), 1);
    assert.equal((await db.collection('orders').doc(orderIds[0]).get()).exists, false);
    const outcomes = await Promise.allSettled(orderIds.map(id => createStoreOrder.run(request(id))));
    const orders = outcomes.filter(result => result.status === 'fulfilled');
    assert.equal(orders.length, 1);
    assert.equal(outcomes.find(result => result.status === 'rejected').reason.code, 'failed-precondition');
    const order = orders[0].value;
    assert.equal(order.total, 499);
    assert.equal(order.items[0].imageUrl, '');
    assert.equal((await db.collection('orders').doc(order.id).get()).get('items')[0].imageUrl, '');
    assert.equal(order.paymentStatus, 'Pending');
    assert.equal((await product.get()).get('stock'), 0);
    assert.equal((await createStoreOrder.run(request(order.id))).id, order.id);
    const cancel = { auth: { uid, token: {} }, data: { orderId: order.id } };
    await assert.rejects(cancelStoreOrder.run({ ...cancel, auth: { uid: 'other', token: {} } }),
      { code: 'permission-denied' });
    await cancelStoreOrder.run(cancel);
    await cancelStoreOrder.run(cancel);
    assert.equal((await product.get()).get('stock'), 1);
    assert.equal((await db.collection('orders').doc(order.id).get()).get('orderStatus'), 'Cancelled');
    assert.equal((await db.collection('codRestrictions').doc(uid).get()).get('orderId'), order.id);
    await assert.rejects(createStoreOrder.run(request(randomUUID())), /pay online/);
    assert.equal((await product.get()).get('stock'), 1);
    assert.equal((await createStoreOrder.run(request(order.id))).orderStatus, 'Cancelled');
  } finally {
    await Promise.all([product.delete(), db.collection('codRestrictions').doc(uid).delete(),
      ...orderIds.map(id => db.collection('orders').doc(id).delete())]);
  }
});

test('reel upload authorization and size limits', async () => {
  const { createReelUpload } = require('./index');
  const uid = randomUUID();
  const admin = db.collection('admins').doc(uid);
  const request = { auth: { uid, token: {} }, data: {
    reelId: randomUUID(), contentType: 'video/mp4', size: 50 * 1024 * 1024
  } };
  try {
    await assert.rejects(createReelUpload.run(request), { code: 'permission-denied' });
    await admin.set({ active: true, isAdmin: true });
    await assert.rejects(createReelUpload.run(request), { code: 'invalid-argument' });
    request.data.size = 100;
    request.data.contentType = 'text/plain';
    await assert.rejects(createReelUpload.run(request), { code: 'invalid-argument' });
  } finally {
    await admin.delete();
  }
});

test('coupon calculation uses eligible catalog subtotal and rejects expired or changed totals', () => {
  const { priceOffer } = require('./offerPricing');
  const b = { id:'offer1', active:true, startsAt:100, endsAt:200, action:'PRODUCT', couponCode:'SAVE10', couponPercent:10, productIds:['p'] };
  const items = [{id:'p',subtotal:200},{id:'q',subtotal:300}];
  const input = {couponCode:'save10',offerExpectedTotal:480};
  assert.deepEqual(priceOffer([b],input,items,500,150), {discount:20,total:480,offerCampaignId:'offer1',couponCode:'SAVE10'});
  assert.throws(()=>priceOffer([b],{...input,offerExpectedTotal:1},items,500,150));
  assert.throws(()=>priceOffer([b],input,items,500,200));
  assert.throws(()=>priceOffer([b,b],input,items,500,150));
  assert.throws(()=>priceOffer([b],input,[{id:'q',subtotal:500}],500,150));
});

test('admin disabling COD also disables QR without changing stock', async () => {
  const settings = db.collection('settings').doc('shop_info');
  const product = db.collection('products').doc(randomUUID());
  const before = await settings.get();
  await product.set({ name: 'Test cable', price: 99, stock: 2, inStock: true });
  try {
    await settings.set({ codEnabled: false, upiEnabled: true, onlinePaymentEnabled: true });
    for (const paymentMethod of ['Cash on Delivery', 'UPI / QR Code on Delivery']) {
      await assert.rejects(createStoreOrder.run({ auth: { uid: randomUUID(), token: {} }, data: {
        orderId: randomUUID(), customerName: 'Test', phone: '9999999999', address: 'Udgir',
        paymentMethod, items: [{ id: product.id, quantity: 1 }]
      }}), /turned off/);
    }
    assert.equal((await product.get()).get('stock'), 2);
  } finally {
    if (before.exists) await settings.set(before.data());
    else await settings.delete();
    await product.delete();
  }
});

test('cancel a paid order with archived and missing inventory exactly once', async () => {
  const uid=randomUUID(), missing=randomUUID();
  const item=db.collection('products').doc(randomUUID());
  const order=db.collection('orders').doc(randomUUID());
  try {
    await item.set({stock:0,archived:true,inStock:false,active:false});
    await order.set({customerId:uid,orderStatus:'Order Placed',stockDeducted:true,paymentStatus:'Paid',
      paymentGatewayRef:'pay_example',items:[{id:item.id,quantity:2},{id:missing,quantity:1}]});
    const cancel={auth:{uid,token:{}},data:{orderId:order.id,reason:'test'}};
    await cancelStoreOrder.run(cancel);
    await cancelStoreOrder.run(cancel);
    const record=(await order.get()).data();
    assert.equal(record.paymentStatus,'Refund Required');
    assert.deepEqual(record.unrestoredItems,[{id:missing,quantity:1}]);
    assert.equal((await db.collection('products').doc(missing).get()).exists,false);
    assert.deepEqual((await item.get()).data(),{stock:2,archived:true,inStock:false,active:false});
  } finally {
    await order.delete();
    await item.delete();
  }
});
