import test from 'node:test';
import assert from 'node:assert/strict';
import worker from './index.js';
import {fields,unpack} from './firestore.js';

const encoder=new TextEncoder();
const b64url=x=>Buffer.from(x).toString('base64url');
const {privateKey,publicKey}=await crypto.subtle.generateKey({name:'RSASSA-PKCS1-v1_5',modulusLength:2048,publicExponent:new Uint8Array([1,0,1]),hash:'SHA-256'},true,['sign','verify']);
const jwk={...(await crypto.subtle.exportKey('jwk',publicKey)),kid:'local-test-key'};
const pkcs8=Buffer.from(await crypto.subtle.exportKey('pkcs8',privateKey)).toString('base64');
const env={FIREBASE_PROJECT_ID:'sk-mobile-staging',STAGING_FIREBASE_PROJECT_ID:'sk-mobile-staging',FIRESTORE_DATABASE:'(default)',ENABLE_STAGING_ORDERS:'true',ENABLE_TEST_PAYMENTS:'true',RAZORPAY_KEY_ID:'rzp_test_fake',RAZORPAY_KEY_SECRET:'fake-local-secret',GOOGLE_SERVICE_ACCOUNT_EMAIL:'fake@local.invalid',GOOGLE_PRIVATE_KEY:`-----BEGIN PRIVATE KEY-----\n${pkcs8}\n-----END PRIVATE KEY-----`};
async function token(sub,change={}){
 const now=Math.floor(Date.now()/1000), head=b64url(JSON.stringify({alg:'RS256',kid:jwk.kid})), body=b64url(JSON.stringify({aud:env.FIREBASE_PROJECT_ID,iss:'https://securetoken.google.com/'+env.FIREBASE_PROJECT_ID,sub,iat:now,auth_time:now,exp:now+3600,...change}));
 return `${head}.${body}.${b64url(await crypto.subtle.sign('RSASSA-PKCS1-v1_5',privateKey,encoder.encode(`${head}.${body}`)))}`;
}
const buyer=await token('buyer'),other=await token('other'),expired=await token('buyer',{exp:1});
const root='projects/sk-mobile-staging/databases/(default)/documents/';
function harness({providerStatus='captured',loseCreate=false}={}){
 const docs=new Map([['products/p',{stock:5,price:100,inStock:true,category:'Chargers'}]]),calls={create:0,payment:0,lookup:0};
 let providerOrder;
 const original=globalThis.fetch;
 globalThis.fetch=async (url,options={})=>{
  url=String(url);
  if(url==='https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com')return Response.json({keys:[jwk]});
  if(url==='https://oauth2.googleapis.com/token')return Response.json({access_token:'mock-token'});
  if(url.startsWith('https://firestore.googleapis.com/')){
   const body=JSON.parse(options.body);
   assert.equal(options.headers.Authorization,'Bearer mock-token');
   if(url.endsWith(':beginTransaction'))return Response.json({transaction:'mock-txn'});
   if(url.endsWith(':batchGet'))return Response.json(body.documents.map(name=>{const key=name.slice(root.length);return docs.has(key)?{found:{name,fields:fields(docs.get(key))}}:{missing:name}}));
   if(url.endsWith(':rollback'))return Response.json({});
   if(url.endsWith(':commit')){
    for(const w of body.writes){const key=w.update.name.slice(root.length);if(w.currentDocument?.exists===false)assert.equal(docs.has(key),false);if(w.currentDocument?.exists===true)assert.equal(docs.has(key),true);const data=unpack(w.update);docs.set(key,w.updateMask?{...docs.get(key),...data}:data)}
    return Response.json({writeResults:[]});
   }
  }
  if(url==='https://api.razorpay.com/v1/orders' && options.method==='POST'){
   calls.create++;assert.match(options.headers.Authorization,/^Basic /);providerOrder={id:'order_fake',...JSON.parse(options.body)};if(loseCreate)throw new Error('mock network failure');return Response.json(providerOrder);
  }
  if(url.startsWith('https://api.razorpay.com/v1/orders?')){calls.lookup++;return Response.json({entity:'collection',count:1,items:[providerOrder]});}
  if(url==='https://api.razorpay.com/v1/payments/pay_fake'){calls.payment++;return Response.json({id:'pay_fake',order_id:'order_fake',amount:20000,currency:'INR',status:providerStatus,captured:providerStatus==='captured',amount_refunded:0,refund_status:null});}
  if(url==='https://api.razorpay.com/v1/orders/order_fake/payments'){calls.payment++;return Response.json({entity:'collection',count:1,items:[{id:'pay_fake',order_id:'order_fake',amount:20000,currency:'INR',status:providerStatus,captured:providerStatus==='captured',amount_refunded:0,refund_status:null}]});}
  throw new Error('Unexpected network request: '+url);
 };
 return {docs,calls,restore(){globalThis.fetch=original}};
}
const checkout={orderId:'o',customerName:'Test',phone:'1234567890',address:'Test address',items:[{id:'p',quantity:2,price:1}],paymentMethod:'Razorpay Test',total:1};
async function post(path,body,identity=buyer,config=env){const r=await worker.fetch(new Request('https://worker.invalid'+path,{method:'POST',headers:{Authorization:'Bearer '+identity,'Content-Type':'application/json'},body:JSON.stringify(body)}),config);return {status:r.status,body:await r.json()};}
async function signature(){const key=await crypto.subtle.importKey('raw',encoder.encode(env.RAZORPAY_KEY_SECRET),{name:'HMAC',hash:'SHA-256'},false,['sign']);return Buffer.from(await crypto.subtle.sign('HMAC',key,encoder.encode('order_fake|pay_fake'))).toString('hex')}

test('HTTP checkout: server price, authentication, ownership, captured verification and repeat idempotency',async()=>{
 const h=harness();try{
  assert.equal((await post('/orders',checkout,expired)).status,401);assert.equal(h.docs.get('products/p').stock,5);
  const created=await post('/orders',checkout);assert.equal(created.status,200);assert.equal(created.body.data.total,200);assert.equal(created.body.data.status,'Payment Pending');assert.equal(h.docs.get('products/p').stock,3);
  assert.equal((await post('/orders',checkout)).status,200);assert.equal(h.docs.get('products/p').stock,3);
  assert.equal((await post('/payments/create',{orderId:'o'},other)).status,400);assert.equal(h.calls.create,0);
  const payment=await post('/payments/create',{orderId:'o',amount:1});assert.equal(payment.status,200);assert.equal(payment.body.data.amount,20000);assert.equal((await post('/payments/create',{orderId:'o'})).status,200);assert.equal(h.calls.create,1);
  assert.equal((await post('/orders/cancel',{orderId:'o'})).status,400);assert.equal(h.docs.get('products/p').stock,3);
  assert.equal((await post('/payments/verify',{orderId:'o',paymentId:'pay_fake',signature:'0'.repeat(64)})).status,400);assert.equal(h.calls.payment,0);assert.equal(h.docs.get('orders/o').paymentStatus,'Pending');
  const verify={orderId:'o',paymentId:'pay_fake',signature:await signature()};assert.equal((await post('/payments/verify',verify,other)).status,400);assert.equal((await post('/payments/verify',verify)).status,200);assert.equal(h.docs.get('orders/o').paymentStatus,'Paid');assert.equal(h.docs.get('orders/o').status,'Order Placed');assert.equal((await post('/payments/verify',verify)).status,200);assert.equal(h.calls.payment,1);assert.ok(h.docs.has('customers/buyer/notifications/SERVER_ORD_o_ORDER_PLACED'));
 }finally{h.restore()}
});
test('HTTP route rejects uncaptured payments and keeps order pending',async()=>{
 const h=harness({providerStatus:'authorized'});try{assert.equal((await post('/orders',checkout)).status,200);assert.equal((await post('/payments/create',{orderId:'o'})).status,200);assert.equal((await post('/payments/verify',{orderId:'o',paymentId:'pay_fake',signature:await signature()})).status,400);assert.equal((await post('/payments/reconcile',{orderId:'o'})).status,400);assert.equal(h.docs.get('orders/o').paymentStatus,'Pending');}finally{h.restore()}
});
test('HTTP route recovers lost order-creation response and lost checkout callback without duplicate POST',async()=>{
 const h=harness({loseCreate:true});try{assert.equal((await post('/orders',checkout)).status,200);assert.equal((await post('/payments/create',{orderId:'o'})).status,400);assert.equal(h.docs.get('orders/o').razorpayCreateState,'creating');assert.equal((await post('/payments/create',{orderId:'o'})).status,200);assert.equal(h.calls.create,1);assert.equal(h.calls.lookup,1);assert.equal((await post('/payments/reconcile',{orderId:'o'},other)).status,400);assert.equal((await post('/payments/reconcile',{orderId:'o'})).status,200);assert.equal(h.docs.get('orders/o').paymentStatus,'Paid');assert.equal((await post('/payments/reconcile',{orderId:'o'})).status,200);assert.equal(h.calls.payment,1);}finally{h.restore()}
});
test('HTTP cancellation before payment creation restores stock only once',async()=>{
 const h=harness();try{assert.equal((await post('/orders',checkout)).status,200);assert.equal((await post('/orders/cancel',{orderId:'o'})).status,200);assert.equal((await post('/orders/cancel',{orderId:'o'})).status,200);assert.equal(h.docs.get('products/p').stock,5);assert.equal((await post('/payments/create',{orderId:'o'})).status,400);assert.equal(h.calls.create,0);}finally{h.restore()}
});
