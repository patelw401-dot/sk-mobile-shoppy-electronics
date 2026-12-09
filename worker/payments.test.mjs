import test from 'node:test';
import assert from 'node:assert/strict';
import {fields,unpack} from './firestore.js';
import {createTestPayment,verifyTestPayment,reconcileTestPayment} from './payments.js';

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
test('ambiguous provider failure never sends a duplicate creation',async()=>{
 const d=db();let posts=0,gets=0;const old=globalThis.fetch;globalThis.fetch=async(_,options)=>{if(options.method==='POST'){posts++;throw new Error('timeout');}gets++;return Response.json({entity:'collection',count:0,items:[]});};
 try{await assert.rejects(createTestPayment(d,'u',{orderId:'o'},env));await assert.rejects(createTestPayment(d,'u',{orderId:'o'},env),/reconciliation/);assert.equal(posts,1);assert.equal(gets,1);}finally{globalThis.fetch=old;}
});
test('lost creation response recovers only the exact matching provider order',async()=>{
 const d=db();let request,posts=0;const old=globalThis.fetch;
 globalThis.fetch=async(url,options)=>{if(options.method==='POST'){posts++;request=JSON.parse(options.body);throw new Error('response lost');}assert.match(url,/orders\?receipt=/);return Response.json({entity:'collection',count:2,items:[{id:'order_wrong',...request,receipt:request.receipt+'extra'},{id:'order_abc',...request}]});};
 try{await assert.rejects(createTestPayment(d,'u',{orderId:'o'},env));assert.equal((await createTestPayment(d,'u',{orderId:'o'},env)).orderId,'order_abc');assert.equal(posts,1);assert.equal(d.data.get('orders/o').razorpayCreateState,'created');}finally{globalThis.fetch=old;}
});
test('recovery rejects ambiguous, truncated, or inconsistent responses',async()=>{
 for(const variant of ['duplicate','truncated','badcount','wrongamount']) {
  const d=db();let request;const old=globalThis.fetch;
  globalThis.fetch=async(_,options)=>{if(options.method==='POST'){request=JSON.parse(options.body);throw new Error('response lost');}const item={id:'order_abc',...request};let items=[item];if(variant==='duplicate')items.push({...item,id:'order_other'});if(variant==='truncated')items=Array.from({length:100},()=>item);if(variant==='wrongamount')item.amount=1;return Response.json({entity:'collection',count:variant==='badcount'?2:items.length,items});};
  try{await assert.rejects(createTestPayment(d,'u',{orderId:'o'},env));await assert.rejects(createTestPayment(d,'u',{orderId:'o'},env));assert.equal(d.data.get('orders/o').razorpayCreateState,'creating');}finally{globalThis.fetch=old;}
 }
});
test('concurrent recovery accepts only the same finalized provider order',async()=>{
 for(const same of [true,false]) {
  const d=db();let request;const old=globalThis.fetch;
  globalThis.fetch=async(_,options)=>{if(options.method==='POST'){request=JSON.parse(options.body);throw new Error('response lost');}Object.assign(d.data.get('orders/o'),{razorpayCreateState:'created',razorpayOrderId:same?'order_abc':'order_other'});return Response.json({entity:'collection',count:1,items:[{id:'order_abc',...request}]});};
  try{await assert.rejects(createTestPayment(d,'u',{orderId:'o'},env));if(same)assert.equal((await createTestPayment(d,'u',{orderId:'o'},env)).orderId,'order_abc');else await assert.rejects(createTestPayment(d,'u',{orderId:'o'},env),/Order changed/);}finally{globalThis.fetch=old;}
 }
});
test('valid signature and captured matching payment required; repeat is idempotent',async()=>{
 const d=db(),o=d.data.get('orders/o');Object.assign(o,{razorpayOrderId:'order_abc',razorpayCreateState:'created'});const sig=await signature();let calls=0;const old=globalThis.fetch;
 globalThis.fetch=async()=>{calls++;return Response.json({id:'pay_abc',order_id:'order_abc',amount:10000,currency:'INR',status:'captured',captured:true,amount_refunded:0,refund_status:null});};
 try{await assert.rejects(verifyTestPayment(d,'u',{orderId:'o',paymentId:'pay_abc',signature:'0'.repeat(64)},env),/signature/);assert.equal(calls,0);assert.deepEqual(await verifyTestPayment(d,'u',{orderId:'o',paymentId:'pay_abc',signature:sig},env),{verified:true});assert.equal(o.paymentStatus,'Pending');assert.equal(d.data.get('orders/o').paymentStatus,'Paid');await verifyTestPayment(d,'u',{orderId:'o',paymentId:'pay_abc',signature:sig},env);assert.equal(calls,1);await assert.rejects(verifyTestPayment(d,'u',{orderId:'o',paymentId:'pay_other',signature:sig},env));}finally{globalThis.fetch=old;}
});
test('uncaptured, wrong amount, and production or live keys fail closed',async()=>{
 for(const change of [{status:'authorized',captured:false},{amount:1},{order_id:'order_wrong'},{currency:'USD'},{amount_refunded:1,refund_status:'partial'},{amount_refunded:0,refund_status:'partial'},{amount_refunded:null},{refund_status:'full'}]){
  const d=db();Object.assign(d.data.get('orders/o'),{razorpayOrderId:'order_abc',razorpayCreateState:'created'});const old=globalThis.fetch;globalThis.fetch=async()=>Response.json({id:'pay_abc',order_id:'order_abc',amount:10000,currency:'INR',status:'captured',captured:true,amount_refunded:0,refund_status:null,...change});
  try{await assert.rejects(verifyTestPayment(d,'u',{orderId:'o',paymentId:'pay_abc',signature:await signature()},env));assert.equal(d.data.get('orders/o').paymentStatus,'Pending');}finally{globalThis.fetch=old;}
 }
 for(const change of [{BACKEND_ENV:'production'},{RAZORPAY_KEY_ID:'rzp_live_abc'},{FIREBASE_PROJECT_ID:'other'},{ENABLE_TEST_PAYMENTS:'false'}]) await assert.rejects(createTestPayment(db(),'u',{orderId:'o'},{...env,...change}));
});
test('order changes during verification cannot mark it paid',async()=>{
 for(const change of [{orderStatus:'Cancelled'},{total:1},{razorpayOrderId:'order_other'},{customerId:'other'}]){
  const d=db();Object.assign(d.data.get('orders/o'),{razorpayOrderId:'order_abc',razorpayCreateState:'created'});const old=globalThis.fetch;
  globalThis.fetch=async()=>{Object.assign(d.data.get('orders/o'),change);return Response.json({id:'pay_abc',order_id:'order_abc',amount:10000,currency:'INR',status:'captured',captured:true,amount_refunded:0,refund_status:null});};
  try{await assert.rejects(verifyTestPayment(d,'u',{orderId:'o',paymentId:'pay_abc',signature:await signature()},env));assert.equal(d.data.get('orders/o').paymentStatus,'Pending');}finally{globalThis.fetch=old;}
 }
});
test('lost callback is recovered only through the stored provider order and owner',async()=>{
 const d=db();Object.assign(d.data.get('orders/o'),{razorpayOrderId:'order_abc',razorpayCreateState:'created'});const old=globalThis.fetch;let calls=0;
 globalThis.fetch=async url=>{calls++;assert.match(url,/\/orders\/order_abc\/payments$/);return Response.json({entity:'collection',count:2,items:[{id:'pay_failed',status:'failed',captured:false},{id:'pay_abc',order_id:'order_abc',amount:10000,currency:'INR',status:'captured',captured:true,amount_refunded:0,refund_status:null}]});};
 try{await assert.rejects(reconcileTestPayment(d,'other',{orderId:'o'},env));assert.equal(calls,0);assert.deepEqual(await reconcileTestPayment(d,'u',{orderId:'o',paymentId:'pay_fake'},env),{verified:true});assert.equal(d.data.get('orders/o').razorpayPaymentId,'pay_abc');assert.equal(d.data.get('orders/o').paymentStatus,'Paid');assert.deepEqual(await reconcileTestPayment(d,'u',{orderId:'o'},env),{verified:true});assert.equal(calls,1);}finally{globalThis.fetch=old;}
});
test('callback recovery fails closed on incomplete, ambiguous, refunded or mismatched results',async()=>{
 const base={id:'pay_abc',order_id:'order_abc',amount:10000,currency:'INR',status:'captured',captured:true,amount_refunded:0,refund_status:null};
 const cases=[{entity:'collection',count:0,items:[]},{entity:'collection',count:1,items:[{...base,status:'authorized',captured:false}]},{entity:'collection',count:1,items:[{...base,amount_refunded:1,refund_status:'partial'}]},{entity:'collection',count:1,items:[{...base,refund_status:'partial'}]},{entity:'collection',count:1,items:[{...base,amount:1}]},{entity:'collection',count:1,items:[{...base,currency:'USD'}]},{entity:'collection',count:1,items:[{...base,order_id:'order_wrong'}]},{entity:'collection',count:2,items:[base,{...base,id:'pay_other'}]},{entity:'collection',count:2,items:[base]},{entity:'collection',count:100,items:Array(100).fill(base)},{entity:'other',count:1,items:[base]}];
 for(const response of cases){const d=db();Object.assign(d.data.get('orders/o'),{razorpayOrderId:'order_abc',razorpayCreateState:'created'});const old=globalThis.fetch;globalThis.fetch=async()=>Response.json(response);
  try{await assert.rejects(reconcileTestPayment(d,'u',{orderId:'o'},env));assert.equal(d.data.get('orders/o').paymentStatus,'Pending');}finally{globalThis.fetch=old;}}
});
test('callback recovery rechecks order in transaction and rejects disabled environments',async()=>{
 for(const change of [{total:1},{customerId:'other'},{status:'Cancelled'},{razorpayOrderId:'order_other'},{razorpayCreateState:'creating'}]){
  const d=db();Object.assign(d.data.get('orders/o'),{razorpayOrderId:'order_abc',razorpayCreateState:'created'});const old=globalThis.fetch;
  globalThis.fetch=async()=>{Object.assign(d.data.get('orders/o'),change);return Response.json({entity:'collection',count:1,items:[{id:'pay_abc',order_id:'order_abc',amount:10000,currency:'INR',status:'captured',captured:true,amount_refunded:0,refund_status:null}]});};
  try{await assert.rejects(reconcileTestPayment(d,'u',{orderId:'o'},env));assert.equal(d.data.get('orders/o').paymentStatus,'Pending');}finally{globalThis.fetch=old;}
 }
 for(const change of [{BACKEND_ENV:'production'},{RAZORPAY_KEY_ID:'rzp_live_abc'},{FIREBASE_PROJECT_ID:'other'},{ENABLE_TEST_PAYMENTS:'false'}])await assert.rejects(reconcileTestPayment(db(),'u',{orderId:'o'},{...env,...change}));
});
