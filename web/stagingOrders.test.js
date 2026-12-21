import './accountCart.test.js';
import './cartStock.test.js';
import './src/productParity.test.js';
import test from 'node:test';
import assert from 'node:assert/strict';
import { stagingConfig, sendStagingOrder } from './src/stagingOrders.js';
import { canPayAtDelivery, isPayOnDelivery } from './src/codEligibility.js';
import { deliveryItems, deliveryQuote, priceReviewRequired, deliveryAttemptKey } from './src/deliveryQuote.js';

import { customerSession } from './src/customerSession.js';

test('form keys change on logout, direct switch and re-login, not on token refresh', () => {
  const alice = {uid: 'A', displayName: 'First customer'};
  const guest = customerSession(null, null);
  const first = customerSession(guest, alice);
  const refresh = customerSession(first, {...alice});
  assert.equal(refresh.revision, first.revision);
  const second = customerSession(refresh, {uid: 'B'});
  assert.notEqual(second.revision, first.revision);
  assert.deepEqual(second.user, {uid: 'B'});
  const logout = customerSession(first, null);
  assert.equal(logout.user, null);
  assert.notEqual(logout.revision, first.revision);
  assert.notEqual(customerSession(logout, alice).revision, first.revision);
  assert.notEqual(customerSession(logout, null).revision, guest.revision);
});

test('COD tracks the exact displayed line prices and requires a new review on a live price change', () => {
  const cart = [{id:'a',quantity:1,price:1399},{id:'b',quantity:1,price:999}];
  const before = deliveryQuote(cart,2398,'');
  const adjusted = [{...cart[0],price:1499},{...cart[1],price:899}];
  assert.deepEqual(deliveryItems(cart).map(i => i.expectedPrice),[1399,999]);
  assert.ok(priceReviewRequired(before, deliveryQuote(adjusted,2398,'')));
  assert.ok(priceReviewRequired(before, deliveryQuote(cart,2400,'')));
  assert.equal(priceReviewRequired(before, before),false);
  assert.equal(priceReviewRequired(before, deliveryQuote(cart,2200,'SAVE')),false);
  const retry = items => deliveryAttemptKey('u',{items,total:items[0].price});
  assert.equal(retry(cart),retry(adjusted));
  assert.notEqual(retry(cart),retry([{...cart[0],quantity:2},cart[1]]));
});

test('checkout conflicts reach the review prompt without retrying automatically', async () => {
  const auth = {app:{options:{projectId:'sk-mobile-staging'}},currentUser:{getIdToken:async ()=>'test'}};
  let calls = 0;
  await assert.rejects(sendStagingOrder('createStoreOrder',{},auth,async () => {
    calls++;
    return Response.json({code:'CHECKOUT_CHANGED'},{status:409});
  }),{code:'CHECKOUT_CHANGED'});
  assert.equal(calls,1);
});

test('delivery payment requires current customer permission and the global switch', () => {
  const result = {uid:'a', allowed:true};
  assert.equal(canPayAtDelivery(true,'a',result),true);
  assert.equal(canPayAtDelivery(false,'a',result),false);
  assert.equal(canPayAtDelivery(true,'b',result),false);
  for (const state of [null, {uid:'a',error:true}, {uid:'a',allowed:false}]) {
    assert.equal(canPayAtDelivery(true,'a',state),false);
  }
  assert.equal(isPayOnDelivery({paymentMethod:'Cash on Delivery'}),true);
  assert.equal(isPayOnDelivery({paymentMethod:'UPI / QR Code on Delivery'}),true);
  assert.equal(isPayOnDelivery({paymentMethod:'Razorpay Online'}),false);
});

const endpoint = 'https://sk-mobile-shoppy-electronics.patelw401.workers.dev';
test('staging uses its own web registration and rejects incomplete or foreign configuration', () => {
  assert.equal(stagingConfig({}), null);
  assert.throws(() => stagingConfig({STAGING_BRANCH_PREVIEW:true}), /requires its Worker/);
  assert.throws(() => stagingConfig({VITE_STAGING_ORDER_API: endpoint}));
  const env = {VITE_STAGING_ORDER_API: endpoint, VITE_STAGING_FIREBASE_API_KEY:'test',
    VITE_STAGING_FIREBASE_APP_ID:'test'};
  assert.equal(stagingConfig(env).projectId,'sk-mobile-staging');
  assert.throws(() => stagingConfig({...env,VITE_STAGING_ORDER_API:'https://example.com'}));
});
test('booking and cancellation send the staging identity and consume the Worker response', async () => {
  const auth = {app:{options:{projectId:'sk-mobile-staging'}},currentUser:{getIdToken:async ()=>'test-token'}};
  for (const [operation,path] of [['createStoreOrder','/orders'],['cancelStoreOrder','/orders/cancel'],['customerCodStatus','/orders/cod-status']]) {
    const result = await sendStagingOrder(operation,{orderId:'test'},auth,async (url,options) => {
      assert.equal(url,endpoint+path);
      assert.equal(options.headers.Authorization,'Bearer test-token');
      assert.equal(options.redirect,'error');
      assert.deepEqual(JSON.parse(options.body),{orderId:'test'});
      return Response.json({data:{id:'test'}});
    });
    assert.equal(result.data.id,'test');
  }
  await assert.rejects(sendStagingOrder('createStoreOrder',{}, {app:{options:{projectId:'other'}}}),/Staging authentication/);
});

test('status requests use the Worker and surface its rejection reason', async () => {
  const auth = {app:{options:{projectId:'sk-mobile-staging'}},currentUser:{getIdToken:async ()=>'test-token'}};
  const payload = {orderId:'example',status:'Confirmed'};
  await assert.rejects(sendStagingOrder('updateStoreOrderStatus',payload,auth,async (url,options) => {
    assert.equal(url,endpoint+'/orders/status');
    assert.equal(options.headers.Authorization,'Bearer test-token');
    assert.deepEqual(JSON.parse(options.body),payload);
    return Response.json({error:'Invalid status transition.'},{status:400});
  }), /Invalid status transition/);
});
