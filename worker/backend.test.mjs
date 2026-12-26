import test from 'node:test';
import assert from 'node:assert/strict';
import worker from './index.js';
import {fields,unpack,encode} from './firestore.js';
import {googleAccessToken} from './auth.js';
const env={FIREBASE_PROJECT_ID:'test'};
test('health is explicitly not ready',async()=>{const r=await worker.fetch(new Request('https://example.com/health'),env);assert.equal(r.status,200);assert.equal((await r.json()).ready,false)});
test('missing token rejected',async()=>{assert.equal((await worker.fetch(new Request('https://example.com/auth-check'),env)).status,401)});
test('malformed token rejected',async()=>{assert.equal((await worker.fetch(new Request('https://example.com/auth-check',{headers:{Authorization:'Bearer invalid'}}),env)).status,401)});
test('unfinished order endpoint fails closed',async()=>{assert.equal((await worker.fetch(new Request('https://example.com/orders',{method:'POST'}),env)).status,503)});
test('Firestore field round trip',()=>{const v={stock:5,active:true,items:[{id:'a',quantity:2}],name:'test',empty:null};assert.deepEqual(unpack({fields:fields(v)}),v)});
test('unsupported numeric input rejected',()=>assert.throws(()=>encode(Infinity)));
test('missing server credentials rejected',async()=>assert.rejects(googleAccessToken({})));

import {createOrder,cancelOrder,updateOrderStatus,codStatus} from './orders.js';
function fakeDb(){
 const data=new Map([['products/p',{stock:5,price:100,inStock:true,category:'Chargers'}]]);
 return {data,name:(c,i)=>c+'/'+i,async transaction(fn){
  const {writes,result}=await fn(async(c,i)=>data.has(c+'/'+i)?{fields:fields(data.get(c+'/'+i))}:null);
  for(const w of writes){const k=w.update.name;const v=unpack(w.update);data.set(k,w.updateMask?{...data.get(k),...v}:v)}
  return result;
 }};
}
const input={orderId:'o',customerName:'Test',phone:'1234567890',address:'Test address',total:200,items:[{id:'p',quantity:2,price:1}]};
test('shipped online orders reject stale cancellation without stock, refund or restriction writes',async()=>{
 for(const status of ['Shipped','Shipped / Out for Delivery','Out for Delivery','shipped']){
  for(const marker of [{paymentGatewayRef:'pay_123'},{paymentMethod:'Razorpay Online'},{id:'RZP-123'},{id:'TEST-RZP-123'}]){
   const db=fakeDb(),orderId=marker.id||'o';
   db.data.set('orders/'+orderId,{...marker,customerId:'u',status,paymentStatus:'Paid',stockDeducted:true,items:input.items});
   const before=structuredClone(db.data);
   await assert.rejects(cancelOrder(db,'u',{orderId,status:'Pending'}),/already shipped/);
   assert.deepEqual(db.data,before);
  }
 }
});

test('pre-dispatch online cancellation still restores stock once and flags the refund',async()=>{
 const db=fakeDb();
 await createOrder(db,'u',input);
 Object.assign(db.data.get('orders/o'),{paymentGatewayRef:'pay_1',paymentStatus:'Paid',paymentMethod:'Razorpay Online',orderStatus:'Preparing / Packed'});
 for(let i=0;i<2;i++)await cancelOrder(db,'u',{orderId:'o'});
 assert.equal(db.data.get('orders/o').paymentStatus,'Refund Required');
 assert.equal(db.data.get('products/p').stock,5);
 assert.equal(db.data.has('codRestrictions/u'),false);
});

test('server price and stock, idempotent order and cancellation',async()=>{
 const db=fakeDb();const o=await createOrder(db,'u',input);assert.equal(o.total,200);assert.equal(db.data.get('products/p').stock,3);
 await createOrder(db,'u',input);assert.equal(db.data.get('products/p').stock,3);
 await assert.rejects(cancelOrder(db,'other',{orderId:'o'}));
 await cancelOrder(db,'u',{orderId:'o'});assert.equal(db.data.get('products/p').stock,5);
 await cancelOrder(db,'u',{orderId:'o'});assert.equal(db.data.get('products/p').stock,5);
});
test('insufficient stock rejected without mutation',async()=>{const db=fakeDb();await assert.rejects(createOrder(db,'u',{...input,items:[{id:'p',quantity:6}]}));assert.equal(db.data.get('products/p').stock,5);assert.equal(db.data.has('orders/o'),false)});

test('only the verified store owner can cancel another customer order',async()=>{
 const db=fakeDb();await createOrder(db,'u',input);db.data.set('admins/a',{active:true,role:'admin'});
 await assert.rejects(cancelOrder(db,'a',{orderId:'o'},{email_verified:false}));
 const email='skmobileshoppyandelectronics@gmail.com';
 await assert.rejects(cancelOrder(db,'a',{orderId:'o'},{email_verified:true,admin:true,email:'other@example.org'}));
 await assert.rejects(cancelOrder(db,'owner',{orderId:'o'},{email_verified:false,email}));
 await cancelOrder(db,'owner',{orderId:'o'},{email_verified:true,email});assert.equal(db.data.get('products/p').stock,5);assert.equal(db.data.get('orders/o').statusHistory.at(-1).updatedBy,'Admin');
});
test('CORS allows configured origin only',async()=>{
 const env={STAGING_WEB_ORIGIN:'https://test.example'};
 const req=origin=>new Request('https://api.example/orders',{method:'OPTIONS',headers:{Origin:origin}});
 assert.equal((await worker.fetch(req('https://evil.example'),env)).status,403);
 const r=await worker.fetch(req('https://test.example'),env);assert.equal(r.status,204);assert.equal(r.headers.get('Access-Control-Allow-Origin'),'https://test.example');
});

test('only the verified owner can advance status, atomically and once per stage', async () => {
 const db = fakeDb();
 await createOrder(db, 'customer', input);
 const claims = {email: 'skmobileshoppyandelectronics@gmail.com', email_verified: true};
 const advance = (status, identity = claims) =>
  updateOrderStatus(db, 'admin', {orderId: 'o', status}, identity);
 await assert.rejects(advance('Confirmed', {...claims, email_verified: false}), /owner/);
 await assert.rejects(advance('Confirmed', {...claims, email: 'other@example.com', admin: true}), /owner/);
 await assert.rejects(advance('Cancelled'), /Unsupported/);
 await assert.rejects(advance('Delivered'), /transition/);
 for (const stage of ['Confirmed', 'Processing', 'Shipped', 'Delivered']) {
  await advance(stage);
  await advance(stage);
  const order = db.data.get('orders/o');
  assert.equal(order.status, stage);
  assert.equal(order.orderStatus, stage);
  assert.equal(order.statusHistory.at(-1).status, stage);
  assert.equal(order.statusHistory.filter(entry => entry.status === stage).length, 1);
 }
 await assert.rejects(advance('Processing'), /transition/);
 await assert.rejects(cancelOrder(db, 'customer', {orderId: 'o'}), /Delivered/);
 assert.equal(db.data.get('products/p').stock, 3);
});

test('legacy pending order can be confirmed and then cancelled only once', async () => {
 const db = fakeDb();
 await createOrder(db, 'customer', input);
 const order = db.data.get('orders/o');
 delete order.orderStatus;
 order.status = 'Pending';
 const confirm = () => updateOrderStatus(db, 'owner', {orderId:'o',status:'Confirmed'},
  {email:'skmobileshoppyandelectronics@gmail.com',email_verified:true});
 await confirm();
 await cancelOrder(db, 'customer', {orderId:'o'});
 await assert.rejects(confirm(), /transition/);
 await cancelOrder(db, 'customer', {orderId:'o'});
 assert.equal(db.data.get('products/p').stock, 5);
});

test('phone categories and missing category rejected without stock mutation',async()=>{
 for(const category of ['Mobile Phones','old-phones','smartphones','pre-owned',undefined]){
  const db=fakeDb(); const product=db.data.get('products/p');
  if(category===undefined) delete product.category; else product.category=category;
  await assert.rejects(createOrder(db,'u',input),/Coming Soon/);
  assert.equal(product.stock,5); assert.equal(db.data.has('orders/o'),false);
 }
});

test('enabled order endpoints reject missing and malformed credentials',async()=>{
 const config={...env,ENABLE_STAGING_ORDERS:'true'};
 for(const path of ['/orders','/orders/cancel','/orders/status']){
  for(const headers of [{},{Authorization:'Bearer invalid'}]){
   const response=await worker.fetch(new Request('https://example.com'+path,{method:'POST',headers,body:'{}'}),config);
   assert.equal(response.status,401);
  }
 }
});
test('invalid quantities and duplicate item stock overflow leave data unchanged',async()=>{
 for(const items of [[{id:'p',quantity:-1}],[{id:'p',quantity:0}],[{id:'p',quantity:1.5}],[{id:'p',quantity:'2'}],[{id:'p',quantity:3},{id:'p',quantity:3}]]){
  const db=fakeDb();await assert.rejects(createOrder(db,'u',{...input,items}));
  assert.equal(db.data.get('products/p').stock,5);assert.equal(db.data.has('orders/o'),false);
 }
});
test('forged order fields ignored and another customer cannot reuse order ID',async()=>{
 const db=fakeDb();
 await assert.rejects(createOrder(db,'u',{...input,total:1}),{name:'Error',message:/Prices or offers changed/});
 const order=await createOrder(db,'u',{...input,customerId:'victim',paymentStatus:'Paid',status:'Delivered',stockDeducted:false});
 assert.equal(order.customerId,'u');assert.equal(order.total,200);assert.equal(order.paymentStatus,'Pending');assert.equal(order.status,'Order Placed');assert.equal(order.stockDeducted,true);
 await assert.rejects(createOrder(db,'other',input),/unavailable/);
 assert.equal(db.data.get('products/p').stock,3);
});

test('trusted order notifications follow committed events and preserve read state on retries',async()=>{
 const db=fakeDb();
 const owner={email:'skmobileshoppyandelectronics@gmail.com',email_verified:true};
 await createOrder(db,'u',{...input,customerId:'victim'});
 const key=status=>'customers/u/notifications/SERVER_ORD_o_'+status;
 const placed=db.data.get(key('ORDER_PLACED'));
 assert.equal(placed.customerId,'u');
 assert.equal(placed.referenceId,'o');
 assert.equal(placed.type,'ORDER');
 placed.isRead=true;
 await createOrder(db,'u',input);
 assert.equal(db.data.get(key('ORDER_PLACED')).isRead,true);
 await assert.rejects(updateOrderStatus(db,'u',{orderId:'o',status:'Confirmed'},{}));
 assert.equal(db.data.has(key('CONFIRMED')),false);
 await updateOrderStatus(db,'owner',{orderId:'o',status:'Confirmed'},owner);
 assert.equal(db.data.get(key('CONFIRMED')).status,'Confirmed');
 db.data.get(key('CONFIRMED')).isRead=true;
 await updateOrderStatus(db,'owner',{orderId:'o',status:'Confirmed'},owner);
 assert.equal(db.data.get(key('CONFIRMED')).isRead,true);
 await assert.rejects(cancelOrder(db,'other',{orderId:'o'}));
 assert.equal(db.data.has(key('CANCELLED')),false);
 await cancelOrder(db,'u',{orderId:'o'});
 assert.equal(db.data.get(key('CANCELLED')).status,'Cancelled');
 assert.equal([...db.data.keys()].filter(k=>k.includes('/notifications/')).length,3);
});

import {createRepair} from './repairs.js';
const repairInput={bookingId:'SKM-REP-12345678-1234-1234-1234-123456789abc',customerName:'Test',phone:'1234567890',brand:'Samsung',model:'Test',problem:'Display',pickupRequired:true,address:'Test address'};
test('repair booking derives identity and status on server and deduplicates retries',async()=>{
 const db=fakeDb();
 const booking=await createRepair(db,'u',{...repairInput,customerId:'victim',repairStatus:'Completed',estimatedCost:'1'});
 assert.equal(booking.customerId,'u');
 assert.equal(booking.repairStatus,'Requested');
 assert.equal(booking.estimatedCost,'');
 const key='customers/u/notifications/SERVER_REP_'+repairInput.bookingId+'_REQUESTED';
 assert.equal(db.data.get(key).referenceId,repairInput.bookingId);
 db.data.get(key).isRead=true;
 await createRepair(db,'u',repairInput);
 assert.equal(db.data.get(key).isRead,true);
 await assert.rejects(createRepair(db,'other',repairInput));
 assert.equal([...db.data.keys()].filter(k=>k.includes('/notifications/')).length,1);
});
test('invalid repair requests do not write data',async()=>{
 for(const change of [{bookingId:'../bad'},{phone:'1'},{brand:''},{problem:''},{address:''}]){
  const db=fakeDb();
  await assert.rejects(createRepair(db,'u',{...repairInput,...change}));
  assert.equal(db.data.size,1);
 }
});
test('repair endpoint rejects missing and malformed credentials',async()=>{
 for(const headers of [{},{Authorization:'Bearer invalid'}]){
  const response=await worker.fetch(new Request('https://example.com/repairs',{method:'POST',headers,body:'{}'}),{...env,ENABLE_STAGING_ORDERS:'true'});
  assert.equal(response.status,401);
 }
});

import {updateRepairStatus} from './repairs.js';
test('repair status requires verified owner and preserves notification read state',async()=>{
 const db=fakeDb();
 await createRepair(db,'u',repairInput);
 const input={bookingId:repairInput.bookingId,status:'Completed'};
 const owner={email:'skmobileshoppyandelectronics@gmail.com',email_verified:true};
 const key='customers/u/notifications/SERVER_REP_'+repairInput.bookingId+'_COMPLETED';
 await assert.rejects(updateRepairStatus(db,'u',input,{}));
 await assert.rejects(updateRepairStatus(db,'owner',input,{...owner,email_verified:false}));
 await assert.rejects(updateRepairStatus(db,'owner',{...input,status:'Invalid'},owner));
 assert.equal(db.data.has(key),false);
 assert.equal(db.data.get('repairBookings/'+repairInput.bookingId).repairStatus,'Requested');
 await updateRepairStatus(db,'owner',input,owner);
 assert.equal(db.data.get(key).customerId,'u');
 assert.equal(db.data.get(key).status,'Completed');
 db.data.get(key).isRead=true;
 await updateRepairStatus(db,'owner',input,owner);
 assert.equal(db.data.get(key).isRead,true);
});

test('production write switch gates all five operations', async () => {
  const production = {BACKEND_ENV: 'production', ENABLE_PRODUCTION_ORDERS: 'false'};
  for (const route of ['/orders', '/orders/cancel', '/orders/status', '/repairs', '/repairs/status']) {
    const request = new Request('https://example.com' + route, {method: 'POST'});
    const response = await worker.fetch(request, production);
    assert.equal(response.status, 503);
    assert.deepEqual(await response.json(), {error: 'Backend not enabled'});
  }
});

test('coupon order uses catalog price and records campaign, rejects changed totals before stock writes', async()=>{
 const db=fakeDb();
 db.data.set('settings/offer_banners',{banners:[{id:'offer1',active:true,startsAt:0,endsAt:0,action:'PRODUCT',couponCode:'SAVE10',couponPercent:10,productIds:['p']}]});
 await assert.rejects(createOrder(db,'u',{...input,couponCode:'SAVE10',offerExpectedTotal:1}));
 assert.equal(db.data.get('products/p').stock,5);
 const order=await createOrder(db,'u',{...input,total:180,couponCode:'save10',offerExpectedTotal:180});
 assert.equal(order.discount,20);assert.equal(order.total,180);assert.equal(order.offerCampaignId,'offer1');
 assert.equal(db.data.get('products/p').stock,3);
 await createOrder(db,'u',{...input,couponCode:'save10',offerExpectedTotal:180});
 assert.equal(db.data.get('products/p').stock,3);
 await cancelOrder(db,'u',{orderId:'o'});
 assert.equal(db.data.get('products/p').stock,5);
});
test('coupon endpoint respects production write gate',async()=>{
 const result=await worker.fetch(new Request('https://example.com/orders/offer',{method:'POST'}),{BACKEND_ENV:'production',ENABLE_PRODUCTION_ORDERS:'false'});
 assert.equal(result.status,503);
});

import {paymentPaths,paymentRoute} from "./paymentRoutes.js";
const paymentEnv={BACKEND_ENV:"staging",FIREBASE_PROJECT_ID:"sk-mobile-staging",STAGING_FIREBASE_PROJECT_ID:"sk-mobile-staging",FIRESTORE_DATABASE:"(default)",ENABLE_STAGING_ORDERS:"true",ENABLE_RAZORPAY_TEST:"true",ENABLE_RAZORPAY_TEST_API:"true",RAZORPAY_KEY_ID:"rzp_test_Mock123",RAZORPAY_KEY_SECRET:"dummy-secret",RAZORPAY_TEST_UIDS:"approved",RAZORPAY_WEBHOOK_SECRET:"separate-dummy-webhook-secret"};
const paymentReq=(path,body="{}")=>new Request("https://example.com"+path,{method:"POST",body});
test("all payment routes disabled in production and by default",async()=>{
 for(const path of paymentPaths)for(const override of [{BACKEND_ENV:"production"},{ENABLE_RAZORPAY_TEST_API:"false"},{ENABLE_STAGING_ORDERS:"false"},{FIREBASE_PROJECT_ID:"prod"}]){
  assert.equal((await worker.fetch(paymentReq(path),{...paymentEnv,...override})).status,503);
 }
});
test("customer payment routes require auth and test allowlist; refund requires verified owner",async()=>{
 const reply=(data,status=200)=>new Response(JSON.stringify(data),{status});
 const noDb=async()=>assert.fail("DB must not be opened");
 for(const path of paymentPaths.filter(p=>p.startsWith("/payments/test/")&&!p.endsWith("webhook"))){
  assert.equal((await worker.fetch(paymentReq(path),paymentEnv)).status,401);
  assert.equal((await paymentRoute(paymentReq(path),paymentEnv,reply,{auth:async()=>({sub:"unapproved"}),firestore:noDb})).status,403);
 }
 assert.equal((await paymentRoute(paymentReq("/payments/test/start","x".repeat(65537)),paymentEnv,reply,{auth:async()=>({sub:"approved"}),firestore:noDb})).status,400);
 assert.equal((await paymentRoute(paymentReq("/payments/test/start","null"),paymentEnv,reply,{auth:async()=>({sub:"approved"}),firestore:noDb})).status,400);
});
test("unsigned webhook rejected before database access",async()=>{
 const reply=(data,status=200)=>new Response(JSON.stringify(data),{status});
 assert.equal((await paymentRoute(paymentReq("/payments/test/webhook"),paymentEnv,reply,{firestore:async()=>assert.fail("DB must not be opened")})).status,401);
});

test("live endpoints require exact production configuration and explicit enable switch",async()=>{
 const live={...paymentEnv,BACKEND_ENV:"production",FIREBASE_PROJECT_ID:"gen-lang-client-0232823199",FIRESTORE_DATABASE:"ai-studio-android-skmobile-a123a057-9048-4d09-88d8-cfb38e18df87",ENABLE_PRODUCTION_ORDERS:"true",ENABLE_RAZORPAY_LIVE_API:"true",ENABLE_RAZORPAY_LIVE_CHECKOUT:"false",RAZORPAY_KEY_ID:"rzp_live_Mock123",RAZORPAY_LIVE_UIDS:"approved"};
 const reply=(data,status=200)=>new Response(JSON.stringify(data),{status});
 const noDb=async()=>assert.fail("DB must not be opened");
 assert.equal((await worker.fetch(paymentReq("/payments/test/start"),live)).status,503);
 assert.equal((await worker.fetch(paymentReq("/payments/live/start"),{...live,RAZORPAY_KEY_ID:"rzp_test_Mock123"})).status,503);
 assert.equal((await worker.fetch(paymentReq("/payments/live/start"),{...live,ENABLE_RAZORPAY_LIVE_API:"false"})).status,503);
 assert.equal((await paymentRoute(paymentReq("/payments/live/start"),live,reply,{auth:async()=>({sub:"approved"}),firestore:noDb})).status,503);
 assert.equal((await paymentRoute(paymentReq("/payments/live/start"),{...live,ENABLE_RAZORPAY_LIVE_CHECKOUT:"true"},reply,{auth:async()=>({sub:"other"}),firestore:noDb})).status,403);
});
test('browser payment preflight is restricted to explicit HTTPS origin and authenticated payment routes',async()=>{
 const base={BACKEND_ENV:'production'};
 const req=(origin,path='/payments/live/availability')=>new Request('https://api.example'+path,{method:'OPTIONS',headers:{Origin:origin}});
 assert.equal((await worker.fetch(req('https://shop.example'),base)).status,403);
 const env={...base,PRODUCTION_PAYMENT_WEB_ORIGIN:'https://shop.example'};
 assert.equal((await worker.fetch(req('https://shop.example'),env)).status,204);
 assert.equal((await worker.fetch(req('https://other.example'),env)).status,403);
 assert.equal((await worker.fetch(req('https://shop.example','/payments/live/refund'),env)).status,204);
 assert.equal((await worker.fetch(req('https://shop.example','/orders'),env)).status,403);
 assert.equal((await worker.fetch(req('https://shop.example'),{...base,PRODUCTION_PAYMENT_WEB_ORIGIN:'https://shop.example/path'})).status,403);
});
import {paymentDiagnostic} from "./paymentRoutes.js";
test("payment diagnostics classify errors without leaking arbitrary messages",()=>{
 assert.deepEqual(paymentDiagnostic(new Error("Razorpay request failed (401)")),{category:"gateway_http",upstreamStatus:401});
 assert.deepEqual(paymentDiagnostic(new Error("Firestore request failed: 409")),{category:"firestore_http",upstreamStatus:409});
 assert.deepEqual(paymentDiagnostic(new Error("Invalid stored receipt")),{category:"invalid_stored_receipt"});
 assert.deepEqual(paymentDiagnostic(new Error("Razorpay transport failed")),{category:"gateway_transport"});
 assert.deepEqual(paymentDiagnostic(new Error("secret private details")),{category:"unclassified"});
});

test('public live checkout allows any authenticated customer, keeps auth and owner-only refunds',async()=>{
 const live={...paymentEnv,BACKEND_ENV:'production',FIREBASE_PROJECT_ID:'gen-lang-client-0232823199',FIRESTORE_DATABASE:'ai-studio-android-skmobile-a123a057-9048-4d09-88d8-cfb38e18df87',ENABLE_PRODUCTION_ORDERS:'true',ENABLE_RAZORPAY_LIVE_API:'true',ENABLE_RAZORPAY_LIVE_CHECKOUT:'true',ENABLE_RAZORPAY_PUBLIC_CHECKOUT:'true',RAZORPAY_KEY_ID:'rzp_live_Mock123',RAZORPAY_LIVE_UIDS:'approved'};
 const reply=(data,status=200)=>new Response(JSON.stringify(data),{status});
 const noDb=async()=>assert.fail('DB must not be opened');
 const auth=async()=>({sub:'ordinary-customer'});
 const r=await paymentRoute(paymentReq('/payments/live/availability'),live,reply,{auth,firestore:async()=>fakeDb()});
 assert.equal(r.status,200);assert.deepEqual((await r.json()).data,{testMode:false,checkoutEnabled:true,publicCheckout:true});
 assert.equal((await paymentRoute(paymentReq('/payments/live/availability'),live,reply,{auth:async()=>{throw Error('unauthenticated')},firestore:noDb})).status,401);
 assert.equal((await paymentRoute(paymentReq('/payments/live/refund'),live,reply,{auth,firestore:noDb})).status,403);
 assert.equal((await paymentRoute(paymentReq('/payments/live/start'),{...live,ENABLE_RAZORPAY_LIVE_CHECKOUT:'false'},reply,{auth,firestore:noDb})).status,503);
 assert.equal((await paymentRoute(paymentReq('/payments/test/availability'),{...paymentEnv,ENABLE_RAZORPAY_PUBLIC_CHECKOUT:'true'},reply,{auth,firestore:noDb})).status,403);
});

test('payment database limit is a temporary failure, never a new payment or empty pending state',async()=>{
 const reply=(data,status=200)=>new Response(JSON.stringify(data),{status});
 let calls=0;
 const deps={auth:async()=>({sub:'approved'}),firestore:async()=>({transaction:async()=>{calls++;throw Error('Firestore request failed: 429');}})};
 for(const path of ['/payments/test/pending','/payments/test/start']){
  const r=await paymentRoute(paymentReq(path,JSON.stringify({sessionId:'12345678-1234-4234-8234-123456789abc'})),paymentEnv,reply,deps);
  assert.equal(r.status,503);
  const body=await r.json();assert.equal(body.code,'PAYMENT_DATABASE_LIMIT');assert.equal(body.retryAfterSeconds,60);assert.equal('data' in body,false);
 }
 assert.equal(calls,2);
 const r=await paymentRoute(paymentReq('/payments/test/pending'),paymentEnv,reply,{...deps,firestore:async()=>({transaction:async()=>{throw Error('Existing payment requires reconciliation');}})});
 assert.equal(r.status,409);assert.equal((await r.json()).code,'PAYMENT_RECONCILIATION_REQUIRED');
});
test('webhook invalid signature remains rejected before DB and valid signature reaches DB',async()=>{
 const {createHmac}=await import('node:crypto');
 const reply=(data,status=200)=>new Response(JSON.stringify(data),{status});
 const raw=JSON.stringify({event:'unrelated.test'});
 const signature=createHmac('sha256',paymentEnv.RAZORPAY_WEBHOOK_SECRET).update(raw).digest('hex');
 let dbCalls=0;
 const send=(body,sig)=>paymentRoute(new Request('https://example.com/payments/test/webhook',{method:'POST',body,headers:sig===null?{}:{'X-Razorpay-Signature':sig}}),paymentEnv,reply,{firestore:async()=>{dbCalls++;return {};}});
 for(const [body,sig] of [[raw,null],[raw,'bad'],[raw,'0'.repeat(64)],[raw+' ',signature]]){
  assert.equal((await send(body,sig)).status,401);
 }
 assert.equal(dbCalls,0);
 assert.equal((await send(raw,signature)).status,200);
 assert.equal(dbCalls,1);
 assert.equal(paymentDiagnostic(Error('Payment session state changed')).category,'payment_session_state_changed');
 assert.equal(paymentDiagnostic(Error('Checkout exceeds ₹10; update your app for public checkout')).category,'old_checkout_version');
});

test('admin switches govern all pay-at-delivery orders, including QR and legacy settings',async()=>{
 const db=fakeDb();
 db.data.set('settings/store_config',{codEnabled:false});
 const qr={...input,paymentMethod:'UPI / QR Code on Delivery'};
 for(const payload of [input,qr,{...input,paymentMethod:'Online',codEnabled:true},{...input,couponCode:'SAVE10'}])
  await assert.rejects(createOrder(db,'u',payload),/turned off/);
 assert.equal(db.data.get('products/p').stock,5);
 assert.equal(db.data.has('orders/o'),false);
 db.data.set('settings/shop_info',{codEnabled:true,upiEnabled:false,onlinePaymentEnabled:false});
 await assert.rejects(createOrder(db,'u',qr),/turned off/);
 const order=await createOrder(db,'u',input);
 assert.equal(order.paymentMethod,'Cash on Delivery');
 db.data.set('settings/shop_info',{codEnabled:false,upiEnabled:true});
 assert.equal((await createOrder(db,'u',input)).id,order.id);
 await assert.rejects(createOrder(db,'u',{...qr,orderId:'different'}),/turned off/);
 await cancelOrder(db,'u',input);
 assert.equal(db.data.get('products/p').stock,5);
});
test('only the configured production storefront may use customer order routes',async()=>{
 const origin='https://shop.example';
 const prod={BACKEND_ENV:'production',FIREBASE_PROJECT_ID:'gen-lang-client-0232823199',FIRESTORE_DATABASE:'ai-studio-android-skmobile-a123a057-9048-4d09-88d8-cfb38e18df87',ENABLE_PRODUCTION_ORDERS:'true',PRODUCTION_PAYMENT_WEB_ORIGIN:origin};
 const req=(path,host=origin,method='OPTIONS')=>worker.fetch(new Request('https://api.example'+path,{method,headers:{Origin:host}}),prod);
 for(const path of ['/orders','/orders/offer','/orders/cancel','/orders/cod-status']){
  assert.equal((await req(path)).status,204);
  assert.equal((await req(path,'https://other.example')).status,403);
  assert.equal((await req(path,origin,'POST')).status,401);
 }
 for(const path of ['/orders/status','/repairs'])assert.equal((await req(path)).status,403);
});
test('availability and start obey online switch even with a forged client override',async()=>{
 const reply=(data,status=200)=>new Response(JSON.stringify(data),{status});
 const db=fakeDb();
 const deps={auth:async()=>({sub:'approved'}),firestore:async()=>db};
 db.data.set('settings/shop_info',{onlinePaymentEnabled:false,codEnabled:true});
 const availability=async()=> (await (await paymentRoute(paymentReq('/payments/test/availability'),paymentEnv,reply,deps)).json()).data;
 assert.equal((await availability()).checkoutEnabled,false);
 const start=await paymentRoute(paymentReq('/payments/test/start',JSON.stringify({sessionId:'12345678-1234-4234-8234-123456789abc',onlinePaymentEnabled:true})),paymentEnv,reply,deps);
 assert.equal(start.status,403);assert.equal((await start.json()).code,'ONLINE_DISABLED');
 db.data.set('settings/shop_info',{onlinePaymentEnabled:true,codEnabled:false});
 assert.equal((await availability()).checkoutEnabled,true);
});

for(const paymentMethod of ['Cash on Delivery','UPI / QR Code on Delivery']){
 test(paymentMethod+' customer cancellation blocks only that customer, including QR and coupons',async()=>{
  const db=fakeDb();
  assert.deepEqual(await codStatus(db,'u'),{allowed:true});
  await createOrder(db,'u',{...input,paymentMethod});
  await assert.rejects(cancelOrder(db,'other',input));
  assert.equal((await codStatus(db,'u')).allowed,true);
  await cancelOrder(db,'u',input);
  const marker=db.data.get('codRestrictions/u');
  assert.equal(marker.orderId,input.orderId);
  assert.deepEqual(await codStatus(db,'u'),{allowed:false});
  assert.equal((await codStatus(db,'other')).allowed,true);
  await cancelOrder(db,'u',input);
  assert.equal(db.data.get('codRestrictions/u'),marker);
  assert.equal((await createOrder(db,'u',input)).orderStatus,'Cancelled');
  for(const method of ['Cash on Delivery','UPI / QR Code on Delivery','Razorpay Online']){
   await assert.rejects(createOrder(db,'u',{...input,orderId:'next',paymentMethod:method,codAllowed:true}),/pay online/);
  }
  await assert.rejects(createOrder(db,'u',{...input,orderId:'offer',couponCode:'SALE'}),/pay online/);
  assert.equal(db.data.has('orders/next'),false);
  assert.equal(db.data.get('products/p').stock,5);
  await createOrder(db,'other',{...input,orderId:'other'});
 });
}
test('owner cancellation, delivery and online cancellation preserve customer COD',async()=>{
 for(const scenario of ['owner','delivered','paid']){
  const db=fakeDb();
  await createOrder(db,'u',input);
  const order=db.data.get('orders/o');
  if(scenario==='owner'){
   await cancelOrder(db,'owner',input,{email_verified:true,email:'skmobileshoppyandelectronics@gmail.com'});
   await cancelOrder(db,'u',input);
  }else if(scenario==='delivered'){
   order.orderStatus=order.status='Delivered';
   await assert.rejects(cancelOrder(db,'u',input),/Delivered/);
  }else{
   Object.assign(order,{paymentMethod:'Razorpay Online',paymentGatewayRef:'pay_1',paymentStatus:'Paid'});
   await cancelOrder(db,'u',input);
   assert.equal(db.data.get('orders/o').paymentStatus,'Refund Required');
  }
  assert.equal((await codStatus(db,'u')).allowed,true);
  await createOrder(db,'u',{...input,orderId:'new'});
 }
});
test('missing legacy product is recorded without recreating it or blocking a paid cancellation',async()=>{
 const db=fakeDb();
 await createOrder(db,'u',input);
 Object.assign(db.data.get('orders/o'),{paymentGatewayRef:'pay_1',paymentStatus:'Paid',paymentMethod:'Razorpay Online'});
 db.data.delete('products/p');
 await cancelOrder(db,'u',input);
 const order=db.data.get('orders/o');
 assert.equal(order.paymentStatus,'Refund Required');
 assert.equal(order.stockDeducted,false);
 assert.deepEqual(order.unrestoredItems,[{id:'p',quantity:2}]);
 assert.equal(db.data.has('products/p'),false);
});
test('archived product receives stock once without relisting',async()=>{
 const db=fakeDb();
 await createOrder(db,'u',input);
 Object.assign(db.data.get('products/p'),{archived:true,active:false,inStock:false});
 await cancelOrder(db,'u',input);
 await cancelOrder(db,'u',input);
 assert.equal(db.data.get('products/p').stock,5);
 assert.equal(db.data.get('products/p').inStock,false);
});
test('failed cancellation leaves COD available and order unchanged',async()=>{
 const db=fakeDb();
 await createOrder(db,'u',input);
 db.data.get('products/p').stock=-1;
 await assert.rejects(cancelOrder(db,'u',input),/Invalid stock/);
 assert.equal(db.data.get('orders/o').orderStatus,'Order Placed');
 assert.equal((await codStatus(db,'u')).allowed,true);
});

test('COD and doorstep QR stop changed prices before any write and allow a reviewed retry',async()=>{
 for(const paymentMethod of ['Cash on Delivery','UPI / QR Code on Delivery']){
  for(const next of [999,699]){
   const db=fakeDb();
   const product=db.data.get('products/p');
   product.price=next;
   const quote={...input,paymentMethod,total:799,items:[{id:'p',quantity:1,expectedPrice:799}]};
   await assert.rejects(createOrder(db,'u',quote),/No order was placed/);
   assert.deepEqual([...db.data.keys()],['products/p']);
   assert.equal(db.data.get('products/p').stock,5);
   const reviewed={...quote,total:next,items:[{id:'p',quantity:1,expectedPrice:next}]};
   assert.equal((await createOrder(db,'u',reviewed)).total,next);
   assert.equal(db.data.get('products/p').stock,4);
   db.data.get('products/p').price=next+111;
   assert.equal((await createOrder(db,'u',reviewed)).total,next);
   assert.equal(db.data.get('products/p').stock,4);
  }
 }
});
test('multiple items are checked even when opposite price changes leave total unchanged',async()=>{
 const db=fakeDb();
 db.data.get('products/p').price=1499;
 db.data.set('products/q',{stock:3,price:899,inStock:true,category:'Chargers'});
 const items=[{id:'p',quantity:1,expectedPrice:1399},{id:'q',quantity:1,expectedPrice:999}];
 await assert.rejects(createOrder(db,'u',{...input,total:2398,items}),/No order was placed/);
 assert.equal(db.data.size,2);
 assert.equal(db.data.get('products/p').stock,5);
 assert.equal(db.data.get('products/q').stock,3);
 const updated=[{...items[0],expectedPrice:1499},{...items[1],expectedPrice:899}];
 assert.equal((await createOrder(db,'u',{...input,total:2398,items:updated})).total,2398);
});
test('missing or malformed COD quotes never silently use the current price',async()=>{
 const db=fakeDb();
 for(const total of [undefined,null,0,200.1,-200,'200',NaN,Infinity]){
  await assert.rejects(createOrder(db,'u',{...input,total,offerExpectedTotal:200}),/Update the app/);
 }
 assert.equal(db.data.size,1);
 assert.equal(db.data.get('products/p').stock,5);
});
test('discounted total is checked independently from subtotal and legacy coupon quotes still work',async()=>{
 const db=fakeDb();
 db.data.set('settings/offer_banners',{banners:[{id:'b',active:true,startsAt:0,endsAt:0,action:'PRODUCT',couponCode:'SAVE',couponPercent:10,productIds:['p']}]});
 const discounted={...input,couponCode:'SAVE',offerExpectedTotal:180};
 await assert.rejects(createOrder(db,'u',discounted),/No order was placed/);
 await assert.rejects(createOrder(db,'u',{...discounted,total:170,offerExpectedTotal:170}),/No order was placed/);
 assert.equal(db.data.get('products/p').stock,5);
 assert.equal(db.data.has('orders/o'),false);
 assert.equal((await createOrder(db,'u',{...discounted,total:undefined})).total,180);
});

test('COD enforces delivery settings before stock changes, while retries keep the original order',async()=>{
 for(const homeDeliveryAvailable of [true,false])for(const pickupAvailable of [true,false]){
  for(const [deliveryMethod,allowed] of [[undefined,homeDeliveryAvailable],['Express 2-Hour Delivery in Udgir',homeDeliveryAvailable],['Store Pickup at SK',pickupAvailable],['other',false]]){
   const db=fakeDb();
   db.data.set('settings/shop_info',{homeDeliveryAvailable,pickupAvailable});
   const submit=()=>createOrder(db,'u',{...input,deliveryMethod});
   if(allowed){
    const order=await submit();
    assert.equal(order.deliveryMethod,deliveryMethod??'Standard Free Delivery in Udgir');
    db.data.set('settings/shop_info',{homeDeliveryAvailable:false,pickupAvailable:false});
    assert.equal((await submit()).id,order.id);
    assert.equal(db.data.get('products/p').stock,3);
   }else{
    await assert.rejects(submit(),/delivery or pickup/);
    assert.equal(db.data.get('products/p').stock,5);
    assert.equal(db.data.has('orders/o'),false);
   }
  }
 }
});

test('legacy COD references stay eligible for cancellation with one stock restore and one COD restriction',async()=>{
 const db=fakeDb();
 await createOrder(db,'u',input);
 Object.assign(db.data.get('orders/o'),{paymentGatewayRef:'COD-o',paymentMethod:'COD',orderStatus:'Shipped'});
 await cancelOrder(db,'u',{orderId:'o'});
 await cancelOrder(db,'u',{orderId:'o'});
 assert.equal(db.data.get('orders/o').status,'Cancelled');
 assert.equal(db.data.get('products/p').stock,5);
 assert.equal(db.data.get('codRestrictions/u').orderId,'o');
 assert.notEqual(db.data.get('orders/o').paymentStatus,'Refund Required');
});

test('COD drops inline photos without changing order, stock, or catalog', async () => {
 const db=fakeDb(), inline='data:image/jpeg;base64,'+'A'.repeat(32544);
 Object.assign(db.data.get('products/p'),{imageUrl:inline,images:[inline]});
 const order=await createOrder(db,'u',input);
 assert.equal(order.items[0].imageUrl,'');
 assert.equal(order.items[0].id,'p');
 assert.equal(order.total,200);
 assert.equal(db.data.get('products/p').imageUrl,inline);
 assert.equal(db.data.get('products/p').stock,3);
 assert.equal(db.data.get('orders/o').items[0].imageUrl,'');
 assert.ok(JSON.stringify(order).length < inline.length);
});

test('COD and callable photo policies preserve full short URLs and reject oversized or invalid references', async () => {
 const {orderImageUrl}=await import('./orderImage.js');
 const {orderImageUrl:callableImageUrl}=await import('../functions/orderImage.js').then(m=>m.default);
 const url='https://example.com/photos/cover.jpg?token=abc%2Fxyz';
 for(const [product,expected] of [
  [{imageUrl:url},url],
  [{images:[url]},url],
  [{imageUrl:'data:image/jpeg;base64,AAAA',images:[url]},url],
  [{imageUrl:'https://example.com/'+ 'a'.repeat(2000)},''],
  [{imageUrl:'javascript:alert(1)'},''],
  [{imageUrl:'https://user:password@example.com/photo.jpg'},''],
  [{imageUrl:'data:image/jpeg;base64,AAA'},''],
  [{imageUrl:123,images:[null]},'']
 ]) {
  assert.equal(orderImageUrl(product),expected);
  assert.equal(callableImageUrl(product),expected);
  const db=fakeDb();
  Object.assign(db.data.get('products/p'),product);
  const order=await createOrder(db,'u',input);
  assert.equal(order.items[0].imageUrl,expected);
 }
});

test('COD keeps the optional second number alongside the primary',async()=>{
 const db=fakeDb();
 const order=await createOrder(db,'u',{...input,alternatePhone:' 9876543210 '});
 const saved=db.data.get('orders/'+order.id);
 assert.equal(saved.phone,input.phone);
 assert.equal(saved.alternatePhone,'9876543210');
 assert.equal((await createOrder(fakeDb(),'u',{...input,alternatePhone:''})).alternatePhone,undefined);
});

test('a fresh online price conflict asks for review without a pending payment',async()=>{
 const db=fakeDb();
 const payload={...input,sessionId:'12345678-1234-4234-8234-123456789abc',expectedAmountPaise:20000,
  items:[{id:'p',quantity:2,expectedPrice:99}]};
 const reply=(data,status=200)=>new Response(JSON.stringify(data),{status});
 const response=await paymentRoute(paymentReq('/payments/test/start',JSON.stringify(payload)),paymentEnv,reply,
  {auth:async()=>({sub:'approved'}),firestore:async()=>db});
 assert.equal(response.status,409);
 assert.equal((await response.json()).code,'CHECKOUT_CHANGED');
 assert.equal(db.data.has('paymentSessions/'+payload.sessionId),false);
 assert.equal(db.data.has('paymentCustomerLocks/test-approved'),false);
});
