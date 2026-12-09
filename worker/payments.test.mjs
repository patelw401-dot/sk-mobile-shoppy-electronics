import test from 'node:test';
import assert from 'node:assert/strict';
import {fields,unpack} from './firestore.js';
import {createTestPayment,verifyTestPayment} from './payments.js';

const env={FIREBASE_PROJECT_ID:'sk-mobile-staging',STAGING_FIREBASE_PROJECT_ID:'sk-mobile-staging',FIRESTORE_DATABASE:'(default)',ENABLE_TEST_PAYMENTS:'true',RAZORPAY_KEY_ID:'rzp_test_abc',RAZORPAY_KEY_SECRET:'local-test-secret'};
function db() {
 const data=new Map([['orders/o',{customerId:'u',paymentMethod:'Razorpay Test',paymentStatus:'Pending',orderStatus:'Payment Pending',status:'Payment Pending',total:100}]]);
 return {data,name:(c,i)=>c+'/'+i,async transaction(fn){const {writes,result}=await fn(async(c,i)=>data.has(c+'/'+i)?{fields:fields(data.get(c+'/'+i))}:null);for(const w of writes)data.set(w.update.name,{...data.get(w.update.name),...unpack(w.update)});return result;}};
}
async function signature(orderId='order_abc',paymentId='pay_abc') {
 const key=await crypto.subtle.importKey('raw',new TextEncoder().encode(env.RAZORPAY_KEY_SECRET),{name:'HMAC',hash:'SHA-256'},false,['sign']);
 return [...new Uint8Array(await crypto.subtle.sign('HMAC',key,new TextEncoder().encode(orderId+'|'+paymentId)))].map(x=>x.toString(16).padStart(2,'0')).join('');
}
test('creation uses trusted total, saves one provider order and rejects other owners',async()=>{
 const d=db();let calls=0;const old=globalThis.fetch;
 globalThis.fetch=async(_,o)=>{calls++;const request=JSON.parse(o.body);assert.equal(request.amount,10000);return Response.json({id:'order_abc',...request});};
 try{await assert.rejects(createTestPayment(d,'other',{orderId:'o'},env));const a=await createTestPayment(d,'u',{orderId:'o',amount:1},env);assert.equal(a.amount,10000);assert.deepEqual(await createTestPayment(d,'u',{orderId:'o'},env),a);assert.equal(calls,1);}finally{globalThis.fetch=old;}
});
test('ambiguous provider failure cannot create a duplicate',async()=>{
 const d=db();let calls=0;const old=globalThis.fetch;globalThis.fetch=async()=>{calls++;throw new Error('timeout');};
 try{await assert.rejects(createTestPayment(d,'u',{orderId:'o'},env));await assert.rejects(createTestPayment(d,'u',{orderId:'o'},env),/reconciliation/);assert.equal(calls,1);}finally{globalThis.fetch=old;}
});
test('valid signature and captured matching payment required; repeat is idempotent',async()=>{
 const d=db(),o=d.data.get('orders/o');Object.assign(o,{razorpayOrderId:'order_abc',razorpayCreateState:'created'});const sig=await signature();let calls=0;const old=globalThis.fetch;
 globalThis.fetch=async()=>{calls++;return Response.json({id:'pay_abc',order_id:'order_abc',amount:10000,currency:'INR',status:'captured',captured:true});};
 try{await assert.rejects(verifyTestPayment(d,'u',{orderId:'o',paymentId:'pay_abc',signature:'0'.repeat(64)},env),/signature/);assert.equal(calls,0);assert.deepEqual(await verifyTestPayment(d,'u',{orderId:'o',paymentId:'pay_abc',signature:sig},env),{verified:true});assert.equal(o.paymentStatus,'Pending');assert.equal(d.data.get('orders/o').paymentStatus,'Paid');await verifyTestPayment(d,'u',{orderId:'o',paymentId:'pay_abc',signature:sig},env);assert.equal(calls,1);await assert.rejects(verifyTestPayment(d,'u',{orderId:'o',paymentId:'pay_other',signature:sig},env));}finally{globalThis.fetch=old;}
});
test('uncaptured, wrong amount, and production or live keys fail closed',async()=>{
 for(const change of [{status:'authorized',captured:false},{amount:1},{order_id:'order_wrong'},{currency:'USD'}]){
  const d=db();Object.assign(d.data.get('orders/o'),{razorpayOrderId:'order_abc',razorpayCreateState:'created'});const old=globalThis.fetch;globalThis.fetch=async()=>Response.json({id:'pay_abc',order_id:'order_abc',amount:10000,currency:'INR',status:'captured',captured:true,...change});
  try{await assert.rejects(verifyTestPayment(d,'u',{orderId:'o',paymentId:'pay_abc',signature:await signature()},env));assert.equal(d.data.get('orders/o').paymentStatus,'Pending');}finally{globalThis.fetch=old;}
 }
 for(const change of [{BACKEND_ENV:'production'},{RAZORPAY_KEY_ID:'rzp_live_abc'},{FIREBASE_PROJECT_ID:'other'},{ENABLE_TEST_PAYMENTS:'false'}]) await assert.rejects(createTestPayment(db(),'u',{orderId:'o'},{...env,...change}));
});
test('order changes during verification cannot mark it paid',async()=>{
 for(const change of [{orderStatus:'Cancelled'},{total:1},{razorpayOrderId:'order_other'},{customerId:'other'}]){
  const d=db();Object.assign(d.data.get('orders/o'),{razorpayOrderId:'order_abc',razorpayCreateState:'created'});const old=globalThis.fetch;
  globalThis.fetch=async()=>{Object.assign(d.data.get('orders/o'),change);return Response.json({id:'pay_abc',order_id:'order_abc',amount:10000,currency:'INR',status:'captured',captured:true});};
  try{await assert.rejects(verifyTestPayment(d,'u',{orderId:'o',paymentId:'pay_abc',signature:await signature()},env));assert.equal(d.data.get('orders/o').paymentStatus,'Pending');}finally{globalThis.fetch=old;}
 }
});
