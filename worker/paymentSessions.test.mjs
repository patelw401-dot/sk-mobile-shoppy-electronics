import test from "node:test";
import assert from "node:assert/strict";
import {fields,unpack} from "./firestore.js";
import {NewQuoteChanged,startPaymentSession,recordCapturedPayment,fulfillCapturedTestOrder,pendingPaymentSession} from "./paymentSessions.js";
const env={BACKEND_ENV:"staging",FIREBASE_PROJECT_ID:"sk-mobile-staging",STAGING_FIREBASE_PROJECT_ID:"sk-mobile-staging",FIRESTORE_DATABASE:"(default)",ENABLE_RAZORPAY_TEST:"true",RAZORPAY_KEY_ID:"rzp_test_Mock123",RAZORPAY_KEY_SECRET:"dummy-unit-test-secret"};
const input={sessionId:"12345678-1234-4234-8234-123456789abc",customerName:"Test",phone:"1234567890",address:"Test address",items:[{id:"p",quantity:2,price:1}],total:1,paymentStatus:"Paid"};
function fakeDb(){
 const data=new Map([["products/p",{stock:5,price:100,inStock:true,category:"Chargers"}]]);
 let queue=Promise.resolve();
 return {data,name:(c,i)=>c+"/"+i,transaction(fn){
 const run=queue.then(async()=>{
  const {writes,result}=await fn(async(c,i)=>data.has(c+"/"+i)?{fields:fields(data.get(c+"/"+i))}:null);
  for(const w of writes){const k=w.update.name;if(w.currentDocument?.exists===false&&data.has(k))throw new Error("exists");if(w.currentDocument?.exists===true&&!data.has(k))throw new Error("missing");}
  for(const w of writes){const k=w.update.name,v=unpack(w.update);data.set(k,w.updateMask?{...data.get(k),...v}:v);}
  return result;
 });
 queue=run.catch(()=>{});return run;
 }};
}
const gateway=async(e,amountPaise,receipt)=>({gatewayOrderId:"order_Test123",amountPaise,currency:"INR"});
const verified=async(e,s,paymentId)=>({gatewayOrderId:s.gatewayOrderId,amountPaise:s.amountPaise,currency:"INR",paymentId,status:"captured"});
const never=async()=>assert.fail("Unexpected gateway call");
test("customer restricted to prepaid can still start a verified-price online checkout",async()=>{
 const db=fakeDb();
 db.data.set("codRestrictions/u",{orderId:"cancelled",blockedAt:1});
 const session=await startPaymentSession(db,env,"u",{...input,expectedAmountPaise:20000},gateway);
 assert.equal(session.status,"ready");
 assert.equal(session.amountPaise,20000);
 assert.equal(db.data.get("codRestrictions/u").orderId,"cancelled");
});
test("trusted price, durable session, no stock deduction and same-ID replay",async()=>{
 const db=fakeDb();let calls=0;
 const first=await startPaymentSession(db,env,"u",input,async(...args)=>{calls++;return gateway(...args)});
 assert.equal(first.amountPaise,20000);assert.equal(first.status,"ready");
 assert.equal(db.data.get("products/p").stock,5);assert.equal(db.data.has("orders/"+input.sessionId),false);
 assert.equal(db.data.get("paymentSessions/"+input.sessionId).customerId,"u");
 assert.deepEqual(await startPaymentSession(db,env,"u",input,never),first);
 assert.equal(calls,1);await assert.rejects(startPaymentSession(db,env,"other",input,never),/unavailable/);
});
test("ambiguous gateway failure leaves lock and prevents same-ID duplicate gateway creation",async()=>{
 const db=fakeDb();
 await assert.rejects(startPaymentSession(db,env,"u",input,async()=>{throw new Error("network")}),/network/);
 assert.equal(db.data.get("paymentSessions/"+input.sessionId).status,"creating");
 await assert.rejects(startPaymentSession(db,env,"u",input,never),/reconciliation/);
});
test("concurrent duplicate session requests invoke gateway once",async()=>{
 const db=fakeDb();let calls=0;
 const create=async(...args)=>{calls++;return gateway(...args)};
 const outcomes=await Promise.allSettled([startPaymentSession(db,env,"u",input,create),startPaymentSession(db,env,"u",input,create)]);
 assert.equal(calls,1);assert.ok(outcomes.some(x=>x.status==="fulfilled"));
});
test("production, invalid quantity, unavailable products, and phones fail before gateway",async()=>{
 for(const change of [{items:[{id:"p",quantity:6}]},{items:[{id:"p",quantity:0}]},{sessionId:"../bad"}]){
  const db=fakeDb();await assert.rejects(startPaymentSession(db,env,"u",{...input,...change},never));assert.equal(db.data.size,1);
 }
 const db=fakeDb();await assert.rejects(startPaymentSession(db,{...env,BACKEND_ENV:"production"},"u",input,never));assert.equal(db.data.size,1);
 db.data.get("products/p").category="old-phones";
 await assert.rejects(startPaymentSession(db,env,"u",input,never),/Coming Soon/);assert.equal(db.data.size,1);
});
test("capture is bound to owner, persisted once, not marked fulfilled",async()=>{
 const db=fakeDb();await startPaymentSession(db,env,"u",input,gateway);
 const pay={sessionId:input.sessionId,paymentId:"pay_Test123",signature:"test"};
 await assert.rejects(recordCapturedPayment(db,env,"other",pay,never),/unavailable/);
 await assert.rejects(recordCapturedPayment(db,env,"u",pay,async(...args)=>({...await verified(...args),amountPaise:1})),/Unexpected/);
 const result=await recordCapturedPayment(db,env,"u",pay,verified);
 assert.equal(result.status,"captured_pending_fulfillment");
 assert.deepEqual(await recordCapturedPayment(db,env,"u",pay,never),result);
 assert.equal(db.data.get("paymentReceipts/pay_Test123").amountPaise,20000);
 assert.equal(db.data.get("products/p").stock,5);assert.equal(db.data.has("orders/"+input.sessionId),false);
 await assert.rejects(recordCapturedPayment(db,env,"u",{...pay,paymentId:"pay_Other"},never),/already recorded/);
});
test("same captured payment cannot be recorded for another session",async()=>{
 const db=fakeDb();await startPaymentSession(db,env,"u",input,gateway);
 const other={...input,sessionId:"22345678-1234-4234-8234-123456789abc"};
 await startPaymentSession(db,env,"other",other,gateway);
 await recordCapturedPayment(db,env,"u",{sessionId:input.sessionId,paymentId:"pay_Test123"},verified);
 await assert.rejects(recordCapturedPayment(db,env,"other",{sessionId:other.sessionId,paymentId:"pay_Test123"},verified),/conflict/);
});
test("coupon price comes from stored active offer and product, not customer amount",async()=>{
 const db=fakeDb();db.data.set("settings/offer_banners",{banners:[{id:"offer1",active:true,startsAt:0,endsAt:0,action:"PRODUCT",couponCode:"SAVE10",couponPercent:10,productIds:["p"]}]});
 await assert.rejects(startPaymentSession(db,env,"u",{...input,couponCode:"SAVE10",offerExpectedTotal:1},never));
 const result=await startPaymentSession(db,env,"u",{...input,couponCode:"SAVE10",offerExpectedTotal:180},gateway);
 assert.equal(result.amountPaise,18000);
});

const capture=async(db)=>{await startPaymentSession(db,env,"u",input,gateway);await recordCapturedPayment(db,env,"u",{sessionId:input.sessionId,paymentId:"pay_Test123"},verified)};
test("only captured payment fulfills and stock is deducted exactly once",async()=>{
 const db=fakeDb();await startPaymentSession(db,env,"u",input,gateway);
 await assert.rejects(fulfillCapturedTestOrder(db,env,"u",input),/Verified captured/);
 await recordCapturedPayment(db,env,"u",{sessionId:input.sessionId,paymentId:"pay_Test123"},verified);
 await assert.rejects(fulfillCapturedTestOrder(db,env,"other",input),/unavailable/);
 const result=await fulfillCapturedTestOrder(db,env,"u",input);
 assert.equal(result.status,"fulfilled");
 const order=db.data.get("orders/"+result.orderId);
 assert.equal(order.paymentStatus,"Paid");assert.equal(order.paymentGatewayRef,"pay_Test123");
 assert.equal(order.total,200);assert.equal(order.testMode,true);assert.equal(order.customerId,"u");
 assert.equal(db.data.get("products/p").stock,3);
 assert.equal(db.data.get("paymentReceipts/pay_Test123").fulfilledOrderId,result.orderId);
 assert.deepEqual(await fulfillCapturedTestOrder(db,env,"u",input),result);
 assert.equal(db.data.get("products/p").stock,3);
});
test("unavailable stock after capture is retained for reconciliation, not confirmed",async()=>{
 const db=fakeDb();await capture(db);
 db.data.get("products/p").stock=1;
 const result=await fulfillCapturedTestOrder(db,env,"u",input);
 assert.equal(result.status,"captured_pending_fulfillment");assert.equal(result.reason,"stock_unavailable");
 assert.equal(db.data.get("products/p").stock,1);
 assert.equal(db.data.has("orders/TEST-RZP-"+input.sessionId),false);
 assert.equal(db.data.get("paymentReceipts/pay_Test123").fulfilledOrderId,undefined);
 db.data.get("products/p").stock=5;
 assert.equal((await fulfillCapturedTestOrder(db,env,"u",input)).status,"fulfilled");
});
test("missing receipt, existing order collision, and production reject unsafe fulfillment",async()=>{
 const db=fakeDb();await capture(db);
 await assert.rejects(fulfillCapturedTestOrder(db,{...env,BACKEND_ENV:"production"},"u",input));
 db.data.set("orders/TEST-RZP-"+input.sessionId,{customerId:"other"});
 assert.equal((await fulfillCapturedTestOrder(db,env,"u",input)).reason,"order_id_conflict");
 assert.equal(db.data.get("products/p").stock,5);
 db.data.delete("orders/TEST-RZP-"+input.sessionId);
 db.data.delete("paymentReceipts/pay_Test123");
 await assert.rejects(fulfillCapturedTestOrder(db,env,"u",input),/receipt conflict/);
 assert.equal(db.data.get("products/p").stock,5);
});

import {createHmac,webcrypto} from "node:crypto";
import {handleTestWebhook,recoverTestPayment} from "./paymentRecovery.js";
if(!globalThis.crypto)Object.defineProperty(globalThis,"crypto",{value:webcrypto});
const webhookEnv={...env,RAZORPAY_WEBHOOK_SECRET:"separate-dummy-webhook-secret"};
const raw=new TextEncoder().encode(JSON.stringify({event:"payment.captured",payload:{payment:{entity:{id:"pay_Test123",order_id:"order_Test123"}}}}));
const sign=bytes=>createHmac("sha256",webhookEnv.RAZORPAY_WEBHOOK_SECRET).update(bytes).digest("hex");
const deps={lookup:async()=>({id:"order_Test123",receipt:input.sessionId,amount:20000,currency:"INR"}),verify:verified,list:async()=>[{id:"pay_Test123",status:"captured",captured:true}]};
test("webhook rejects forged or modified raw body before lookup",async()=>{
 const db=fakeDb();await startPaymentSession(db,env,"u",input,gateway);
 await assert.rejects(handleTestWebhook(db,webhookEnv,raw,"0".repeat(64),{lookup:never}),/Invalid webhook signature/);
 const modified=new TextEncoder().encode(new TextDecoder().decode(raw)+" ");
 await assert.rejects(handleTestWebhook(db,webhookEnv,modified,sign(raw),{lookup:never}),/Invalid webhook signature/);
 assert.equal(db.data.get("products/p").stock,5);
});
test("signed webhook independently verifies payment and fulfills once even on replay",async()=>{
 const db=fakeDb();await startPaymentSession(db,env,"u",input,gateway);
 const result=await handleTestWebhook(db,webhookEnv,raw,sign(raw),deps);
 assert.equal(result.status,"fulfilled");
 assert.deepEqual(await handleTestWebhook(db,webhookEnv,raw,sign(raw),deps),result);
 assert.equal(db.data.get("products/p").stock,3);
});
test("signed webhook with mismatched gateway amount cannot fulfill",async()=>{
 const db=fakeDb();await startPaymentSession(db,env,"u",input,gateway);
 await assert.rejects(handleTestWebhook(db,webhookEnv,raw,sign(raw),{...deps,lookup:async()=>({id:"order_Test123",receipt:input.sessionId,amount:1,currency:"INR"})}),/mismatch/);
 assert.equal(db.data.get("products/p").stock,5);
});
test("recovery without checkout signature uses server API, checks owner and never repeats stock deduction",async()=>{
 const db=fakeDb();await startPaymentSession(db,env,"u",input,gateway);
 await assert.rejects(recoverTestPayment(db,env,"other",input.sessionId,{list:never}),/unavailable/);
 assert.equal((await recoverTestPayment(db,env,"u",input.sessionId,{list:async()=>[]})).status,"ready");
 const result=await recoverTestPayment(db,env,"u",input.sessionId,deps);
 assert.equal(result.status,"fulfilled");assert.deepEqual(await recoverTestPayment(db,env,"u",input.sessionId,{list:never}),result);
 assert.equal(db.data.get("products/p").stock,3);
});
test("signed capture can reconcile a lost create response",async()=>{
 const db=fakeDb();await assert.rejects(startPaymentSession(db,env,"u",input,async()=>{throw new Error("timeout")}));
 assert.equal((await handleTestWebhook(db,webhookEnv,raw,sign(raw),deps)).status,"fulfilled");
 assert.equal(db.data.get("products/p").stock,3);
});

import {requestTestRefund,recoverTestRefund} from "./paymentRefunds.js";
import {cancelOrder} from "./orders.js";
const refundOwner={sub:"owner",email:"skmobileshoppyandelectronics@gmail.com",email_verified:true};
const refundResult=(e,paymentId,amountPaise,receipt)=>({refundId:"rfnd_Test123",paymentId,amountPaise,receipt,status:"pending"});
test("refund only for verified owner and captured test session, amount from receipt",async()=>{
 const db=fakeDb();await capture(db);
 await assert.rejects(requestTestRefund(db,env,{...refundOwner,email_verified:false},input.sessionId,never),/owner/);
 const result=await requestTestRefund(db,env,refundOwner,input.sessionId,async(...args)=>refundResult(...args));
 assert.equal(result.amountPaise,20000);assert.equal(result.status,"pending");
 assert.deepEqual(await requestTestRefund(db,env,refundOwner,input.sessionId,never),result);
 assert.equal((await fulfillCapturedTestOrder(db,env,"u",input)).status,"refund_pending");
 assert.equal(db.data.get("products/p").stock,5);
 const recovered=await recoverTestRefund(db,env,refundOwner,input.sessionId,async(...args)=>({...refundResult(...args),status:"processed"}));
 assert.equal(recovered.status,"processed");
 assert.equal((await fulfillCapturedTestOrder(db,env,"u",input)).status,"refund_processed");
});
test("fulfilled order must be cancelled before refund, stock restored once",async()=>{
 const db=fakeDb();await capture(db);
 const result=await fulfillCapturedTestOrder(db,env,"u",input);
 await assert.rejects(requestTestRefund(db,env,refundOwner,input.sessionId,never),/Cancel eligible/);
 await cancelOrder(db,"u",{orderId:result.orderId});
 assert.equal(db.data.get("products/p").stock,5);
 await requestTestRefund(db,env,refundOwner,input.sessionId,async(...args)=>({...refundResult(...args),status:"processed"}));
 assert.equal(db.data.get("orders/"+result.orderId).paymentStatus,"Refunded");
 assert.equal(db.data.get("products/p").stock,5);
});
test("refund timeout never retries POST, recovery uses original receipt",async()=>{
 const db=fakeDb();await capture(db);
 await assert.rejects(requestTestRefund(db,env,refundOwner,input.sessionId,async()=>{throw new Error("timeout")}),/timeout/);
 assert.equal((await requestTestRefund(db,env,refundOwner,input.sessionId,never)).status,"creating");
 assert.equal((await recoverTestRefund(db,env,refundOwner,input.sessionId,async()=>null)).status,"creating");
 assert.equal((await recoverTestRefund(db,env,refundOwner,input.sessionId,async(...args)=>({...refundResult(...args),status:"processed"}))).status,"processed");
});
test("refund response mismatch cannot mark payment refunded",async()=>{
 const db=fakeDb();await capture(db);
 await assert.rejects(requestTestRefund(db,env,refundOwner,input.sessionId,async(...args)=>({...refundResult(...args),amountPaise:1})),/mismatch/);
 assert.equal(db.data.get("paymentRefunds/pay_Test123").status,"creating");
 await assert.rejects(requestTestRefund(db,{...env,BACKEND_ENV:"production"},refundOwner,input.sessionId,never));
});

const liveEnv={...env,BACKEND_ENV:"production",FIREBASE_PROJECT_ID:"gen-lang-client-0232823199",FIRESTORE_DATABASE:"ai-studio-android-skmobile-a123a057-4d09-88d8-cfb38e18df87",ENABLE_RAZORPAY_LIVE_API:"true",ENABLE_RAZORPAY_LIVE_CHECKOUT:"true",RAZORPAY_KEY_ID:"rzp_live_Mock123"};
liveEnv.FIRESTORE_DATABASE="ai-studio-android-skmobile-a123a057-9048-4d09-88d8-cfb38e18df87";
test("live pilot requires explicit activation, limits server-priced amount, isolates records and refunds",async()=>{
 const db=fakeDb();
 await assert.rejects(startPaymentSession(db,liveEnv,"u",input,never),/exceeds/);
 db.data.get("products/p").price=5;
 await assert.rejects(startPaymentSession(db,{...liveEnv,ENABLE_RAZORPAY_LIVE_CHECKOUT:"false"},"u",input,never),/disabled/);
 const started=await startPaymentSession(db,liveEnv,"u",input,gateway);
 assert.equal(started.testMode,false);assert.equal(started.amountPaise,1000);
 await assert.rejects(startPaymentSession(db,env,"u",input,never),/unavailable/);
 await recordCapturedPayment(db,liveEnv,"u",{sessionId:input.sessionId,paymentId:"pay_Test123"},verified);
 const result=await fulfillCapturedTestOrder(db,liveEnv,"u",input);
 assert.equal(result.testMode,false);assert.equal(result.orderId,"RZP-"+input.sessionId);
 assert.equal(db.data.get("orders/"+result.orderId).paymentMethod,"Razorpay Online");
 await cancelOrder(db,"u",{orderId:result.orderId});
 const refund=await requestTestRefund(db,liveEnv,refundOwner,input.sessionId,async(...args)=>({...refundResult(...args),status:"processed"}));
 assert.equal(refund.testMode,false);assert.equal(refund.status,"processed");
 assert.equal(db.data.get("products/p").stock,5);
});
test("one unresolved payment per customer across browser and APK",async()=>{
 const db=fakeDb(),other={...input,sessionId:"32345678-1234-4234-8234-123456789abc"};
 await startPaymentSession(db,env,"u",input,gateway);
 await assert.rejects(startPaymentSession(db,env,"u",other,never),/reconciliation/);
 assert.equal((await pendingPaymentSession(db,env,"u")).sessionId,input.sessionId);
 assert.equal((await pendingPaymentSession(db,env,"another")).status,"none");
 await recordCapturedPayment(db,env,"u",{sessionId:input.sessionId,paymentId:"pay_Test123"},verified);
 await fulfillCapturedTestOrder(db,env,"u",input);
 assert.equal((await pendingPaymentSession(db,env,"u")).status,"none");
 await startPaymentSession(db,env,"u",other,gateway);
 assert.equal((await pendingPaymentSession(db,env,"u")).sessionId,other.sessionId);
});
test("client expected total mismatch rejected before durable claim and gateway call",async()=>{
 const db=fakeDb();await assert.rejects(startPaymentSession(db,env,"u",{...input,expectedAmountPaise:100},never),/total changed/);
 assert.equal(db.data.size,1);
});
test("missing checkout recovery closes ID without allowing delayed creation",async()=>{
 const db=fakeDb();const result=await recoverTestPayment(db,env,"u",input.sessionId);
 assert.equal(result.status,"abandoned");
 await assert.rejects(startPaymentSession(db,env,"u",input,never),/reconciliation/);
 assert.equal((await pendingPaymentSession(db,env,"u")).status,"none");
 assert.equal(db.data.get("products/p").stock,5);
});

test("creating recovery uses receipt lookup only, preserves lock if no matching order",async()=>{
 const db=fakeDb();
 await assert.rejects(startPaymentSession(db,env,"u",input,async()=>{throw new Error("network")}));
 const result=await recoverTestPayment(db,env,"u",input.sessionId,{find:async(e,s)=>{assert.equal(s.receipt,input.sessionId);return null},list:never});
 assert.equal(result.status,"creating");
 assert.equal(result.reason,"no_matching_gateway_order");
 await assert.rejects(startPaymentSession(db,env,"u",{...input,sessionId:"22345678-1234-4234-8234-123456789abc"},never),/reconciliation/);
});
test("creating recovery binds only exact matching order then checks capture",async()=>{
 const db=fakeDb();
 await assert.rejects(startPaymentSession(db,env,"u",input,async()=>{throw new Error("network")}));
 const matched={id:"order_Test123",receipt:input.sessionId,amount:20000,currency:"INR",status:"created"};
 await assert.rejects(recoverTestPayment(db,env,"u",input.sessionId,{find:async()=>({...matched,amount:1}),list:never}),/mismatch/);
 const result=await recoverTestPayment(db,env,"u",input.sessionId,{find:async()=>matched,list:async(e,id)=>{assert.equal(id,matched.id);return []}});
 assert.equal(result.status,"ready");assert.equal(result.gatewayOrderId,matched.id);
 assert.equal(db.data.get("products/p").stock,5);
});

test("old live creating session closes only with exact approval and no gateway order",async()=>{
 const db=fakeDb();
 const live={...env,BACKEND_ENV:"production",FIREBASE_PROJECT_ID:"gen-lang-client-0232823199",FIRESTORE_DATABASE:"ai-studio-android-skmobile-a123a057-9048-4d09-88d8-cfb38e18df87",ENABLE_RAZORPAY_LIVE_API:"true",ENABLE_RAZORPAY_LIVE_CHECKOUT:"false",RAZORPAY_KEY_ID:"rzp_live_Mock123",RAZORPAY_RECONCILE_SESSION_ID:input.sessionId};
 db.data.get("products/p").price=5;
 const quote={...input,items:[{id:"p",quantity:1}]};
 await assert.rejects(startPaymentSession(db,{...live,ENABLE_RAZORPAY_LIVE_CHECKOUT:"true"},"u",quote,async()=>{throw new Error("network")}));
 const key="paymentSessions/"+input.sessionId;
 const deps={find:async()=>null,list:never};
 await assert.rejects(recoverTestPayment(db,live,"u",input.sessionId,deps),/not eligible/);
 db.data.get(key).updatedAt=Date.now()-2*60*60*1000;
 assert.equal((await recoverTestPayment(db,{...live,RAZORPAY_RECONCILE_SESSION_ID:""},"u",input.sessionId,deps)).status,"creating");
 assert.equal((await recoverTestPayment(db,{...live,ENABLE_RAZORPAY_LIVE_CHECKOUT:"true"},"u",input.sessionId,deps)).status,"creating");
 db.data.get(key).paymentId="pay_SafetyCheck";
 await assert.rejects(recoverTestPayment(db,live,"u",input.sessionId,deps),/not eligible/);
 delete db.data.get(key).paymentId;
 const result=await recoverTestPayment(db,live,"u",input.sessionId,deps);
 assert.equal(result.status,"abandoned");
 assert.equal(db.data.get(key).abandonReason,"approved_no_matching_gateway_order");
 assert.equal((await pendingPaymentSession(db,live,"u")).status,"none");
 assert.equal(db.data.get("products/p").stock,5);
 assert.equal(db.data.get("paymentCustomerLocks/live-u").sessionId,input.sessionId);
 assert.deepEqual(await recoverTestPayment(db,live,"u",input.sessionId,{find:never}),result);
 const next=await startPaymentSession(db,{...live,ENABLE_RAZORPAY_LIVE_CHECKOUT:"true"},"u",{...quote,sessionId:"22345678-1234-4234-8234-123456789abc"},gateway);
 assert.equal(next.status,"ready");
});

test('public live checkout removes pilot cap for updated clients without trusting client prices',async()=>{
 const publicEnv={...liveEnv,ENABLE_RAZORPAY_PUBLIC_CHECKOUT:'true'};
 const db=fakeDb();
 await assert.rejects(startPaymentSession(db,publicEnv,'u',input,never),/update your app/);
 await assert.rejects(startPaymentSession(db,publicEnv,'u',{...input,publicCheckoutVersion:1,expectedAmountPaise:100},never),/total changed/);
 const started=await startPaymentSession(db,publicEnv,'u',{...input,publicCheckoutVersion:1,expectedAmountPaise:20000},gateway);
 assert.equal(started.amountPaise,20000);assert.equal(started.testMode,false);
 await recordCapturedPayment(db,publicEnv,'u',{sessionId:input.sessionId,paymentId:'pay_Test123'},verified);
 const result=await fulfillCapturedTestOrder(db,publicEnv,'u',input);
 assert.equal(db.data.get('orders/'+result.orderId).paidAmountPaise,20000);
});

const changedId="92345678-1234-4234-8234-123456789abc";
const oldCart={...input,items:[{id:"p",quantity:1}],expectedAmountPaise:79900};
const newCart={...input,sessionId:changedId,expectedAmountPaise:239800,
 items:[{id:"melbon",quantity:1},{id:"oswal",quantity:1}]};
const unused={id:"order_Test123",receipt:input.sessionId,amount:79900,amount_due:79900,
 amount_paid:0,attempts:0,currency:"INR",status:"created"};
const noAttempts={list:async()=>[],lookup:async()=>unused};
async function oldCheckout(){
 const db=fakeDb();
 const product=db.data.get("products/p");
 product.price=799;
 db.data.set("products/melbon",{...product,price:1399});
 db.data.set("products/oswal",{...product,price:999});
 db.data.set("products/other",{...product});
 await startPaymentSession(db,env,"u",oldCart,gateway);
 return db;
}
const review=(db,cart,checks=noAttempts)=>recoverTestPayment(db,env,"u",input.sessionId,checks,cart);
test("₹799 unused checkout is replaced by ₹1399 + ₹999 with a fresh receipt and no stale credentials",async()=>{
 const db=await oldCheckout();
 const result=await review(db,newCart);
 assert.deepEqual(result,{sessionId:input.sessionId,status:"superseded",testMode:true,canStartNew:true});
 assert.equal((await pendingPaymentSession(db,env,"u")).status,"none");
 assert.equal(db.data.get("paymentSessions/"+input.sessionId).amountPaise,79900);
 await assert.rejects(startPaymentSession(db,env,"u",oldCart,never),/reconciliation/);
 const next=await startPaymentSession(db,env,"u",newCart,async(e,amountPaise,receipt)=>{
  assert.equal(amountPaise,239800);assert.equal(receipt,changedId);
  return {gatewayOrderId:"order_New",amountPaise,currency:"INR"};
 });
 assert.equal(next.amountPaise,239800);assert.equal(next.gatewayOrderId,"order_New");
 assert.deepEqual((await review(db,oldCart)),{sessionId:input.sessionId,status:"superseded",testMode:true});
 assert.equal((await pendingPaymentSession(db,env,"u")).sessionId,changedId);
 assert.equal(db.data.get("products/p").stock,5);
});
test("only a matching fresh quote can resume the original payment, including after a device change",async()=>{
 const db=await oldCheckout();
 const result=await review(db,oldCart);
 assert.equal(result.checkoutMatched,true);assert.equal(result.status,"ready");
 assert.equal(result.gatewayOrderId,unused.id);assert.equal(result.amountPaise,79900);
 assert.equal((await pendingPaymentSession(db,env,"u")).sessionId,input.sessionId);
 for(const diff of [{items:[{id:"other",quantity:1}]},{address:"Different address"},
  {items:[{id:"p",quantity:1,color:"red"}]},{deliveryMethod:"Pickup"}]){
  const other=await oldCheckout(),change={...oldCart,...diff};
  await assert.rejects(startPaymentSession(other,env,"u",change,never),/changed/);
  const outcome=await review(other,change);
  assert.equal(outcome.status,"superseded");assert.equal(outcome.gatewayOrderId,undefined);
 }
});
test("stale total, invalid coupon, unavailable item or ownership change retains the old lock",async()=>{
 const db=await oldCheckout();
 await assert.rejects(review(db,{...newCart,expectedAmountPaise:79900}),/total changed/);
 await assert.rejects(review(db,{...oldCart,couponCode:"EXPIRED"}),/Coupon/);
 await assert.rejects(review(db,{...newCart,items:[{id:"unknown",quantity:1}]}),/unavailable/);
 await assert.rejects(recoverTestPayment(db,env,"other",input.sessionId,{list:never},newCart),/unavailable/);
 assert.equal((await pendingPaymentSession(db,env,"u")).sessionId,input.sessionId);
 await assert.rejects(startPaymentSession(db,env,"u",newCart,never),/reconciliation/);
});
test("uncertain, authorized, failed or partially paid attempts never release or reopen checkout",async()=>{
 const db=await oldCheckout();
 for(const status of ["created","authorized","failed","refunded","unknown"]){
  const result=await review(db,newCart,{list:async()=>[{status,captured:false}],lookup:never});
  assert.equal(result.status,"payment_pending");assert.equal(result.clientKeyId,undefined);
 }
 for(const change of [{status:"attempted"},{status:"paid"},{attempts:1},{attempts:undefined},{amount_paid:1},{amount_due:0}]){
  const result=await review(db,newCart,{...noAttempts,lookup:async()=>({...unused,...change})});
  assert.equal(result.status,"payment_pending");assert.equal(result.canStartNew,undefined);
 }
 for(const change of [{id:"order_other"},{receipt:changedId},{amount:99900},{currency:"USD"}])
  await assert.rejects(review(db,newCart,{...noAttempts,lookup:async()=>({...unused,...change})}),/mismatch/);
 await assert.rejects(review(db,newCart,{...noAttempts,lookup:async()=>{throw new Error("timeout")}}),/timeout/);
 assert.equal((await pendingPaymentSession(db,env,"u")).sessionId,input.sessionId);
});
test("capture before or during checkout review stops replacement",async()=>{
 const db=await oldCheckout();
 const checked=await review(db,newCart,{...deps,lookup:never});
 assert.equal(checked.status,"fulfilled");assert.equal(checked.canStartNew,undefined);
 assert.equal(db.data.get("orders/"+checked.orderId).total,799);
 const racing=await oldCheckout();
 await assert.rejects(review(racing,newCart,{...noAttempts,lookup:async()=>{
  await recordCapturedPayment(racing,env,"u",{sessionId:input.sessionId,paymentId:"pay_original"},verified);
  return unused;
 }}),/Session changed/);
 assert.equal((await pendingPaymentSession(racing,env,"u")).status,"captured_pending_fulfillment");
 await assert.rejects(startPaymentSession(racing,env,"u",newCart,never),/reconciliation/);
});
test("simultaneous cart changes cannot retire the same checkout twice",async()=>{
 const db=await oldCheckout();
 const results=await Promise.allSettled([review(db,newCart),review(db,newCart)]);
 assert.equal(results.filter(r=>r.value?.canStartNew).length,1);
});
test("late signed capture stays attached to the original ₹799 receipt exactly once",async()=>{
 const db=await oldCheckout();
 await review(db,newCart);
 await startPaymentSession(db,env,"u",newCart,async(e,amountPaise)=>({gatewayOrderId:"order_New",amountPaise,currency:"INR"}));
 const send=()=>handleTestWebhook(db,webhookEnv,raw,sign(raw),{lookup:async()=>({...unused,status:"paid"}),verify:verified});
 const result=await send();assert.equal(result.status,"fulfilled");assert.deepEqual(await send(),result);
 assert.equal(db.data.get("orders/"+result.orderId).total,799);
 assert.equal(db.data.get("products/p").stock,4);assert.equal(db.data.get("products/melbon").stock,5);
 assert.equal((await pendingPaymentSession(db,env,"u")).sessionId,changedId);
});

test('turning off Razorpay prevents new starts, replays and reopening a pending session',async()=>{
 const db=await oldCheckout();
 db.data.set("settings/shop_info",{onlinePaymentEnabled:false,codEnabled:false});
 await assert.rejects(startPaymentSession(db,env,"u",newCart,never),/Online payment disabled/);
 await assert.rejects(startPaymentSession(db,env,"u",oldCart,never),/Online payment disabled/);
 for(const cart of [undefined,oldCart,newCart]){
  const blocked=await review(db,cart);
  assert.deepEqual(blocked,{sessionId:input.sessionId,status:"online_disabled",testMode:true});
 }
 assert.equal((await pendingPaymentSession(db,env,'u')).sessionId,input.sessionId);
 db.data.set("settings/shop_info",{onlinePaymentEnabled:true,codEnabled:false});
 assert.equal((await review(db,oldCart)).checkoutMatched,true);
});
test('turning off online payment mid-start retains receipt but withholds gateway credentials',async()=>{
 const db=fakeDb();
 const result=await startPaymentSession(db,env,'u',input,async(...args)=>{
  db.data.set('settings/shop_info',{onlinePaymentEnabled:false});
  return gateway(...args);
 });
 assert.equal(result.status,'online_disabled');assert.equal(result.clientKeyId,undefined);
 assert.equal(db.data.get('paymentSessions/'+input.sessionId).gatewayOrderId,'order_Test123');
 assert.equal((await recoverTestPayment(db,env,'u',input.sessionId,deps)).status,'fulfilled');
});
test('both switches off still allow verified captures and prevent duplicate fulfillment',async()=>{
 const db=await oldCheckout();
 db.data.set("settings/shop_info",{onlinePaymentEnabled:false,codEnabled:false});
 const paid=await review(db,newCart,deps);
 assert.equal(paid.status,"fulfilled");
 assert.deepEqual(await review(db,newCart,deps),paid);
 assert.equal(db.data.get('products/p').stock,4);
});
test('a customer can close only a verified unused session when switching to COD while online is off',async()=>{
 const db=await oldCheckout();
 const close=(checks=noAttempts)=>recoverTestPayment(db,env,'u',input.sessionId,checks,undefined,true);
 await assert.rejects(close(),/Session changed/);
 db.data.set('settings/shop_info',{onlinePaymentEnabled:false,codEnabled:false});
 await assert.rejects(close(),/Session changed/);
 db.data.set('settings/shop_info',{onlinePaymentEnabled:false,codEnabled:true});
 assert.equal((await close({...noAttempts,lookup:async()=>({...unused,attempts:1})})).status,'payment_pending');
 assert.equal((await pendingPaymentSession(db,env,'u')).sessionId,input.sessionId);
 const outcome=await close();
 assert.deepEqual(outcome,{sessionId:input.sessionId,status:'superseded',testMode:true});
 assert.equal((await pendingPaymentSession(db,env,'u')).status,'none');
});

test("online checkout checks both fulfillment switches before gateway creation",async()=>{
 for(const homeDeliveryAvailable of [true,false])for(const pickupAvailable of [true,false]){
  for(const [deliveryMethod,allowed] of [["Standard Free Delivery in Udgir",homeDeliveryAvailable],["Express 2-Hour Delivery in Udgir",homeDeliveryAvailable],["Store Pickup at SK",pickupAvailable],["unknown",false]]){
   const db=fakeDb();
   db.data.set("settings/store_config",{homeDeliveryAvailable,pickupAvailable});
   const start=startPaymentSession(db,env,"u",{...input,deliveryMethod},allowed?gateway:never);
   if(allowed)assert.equal((await start).status,"ready");
   else{
    await assert.rejects(start,/Delivery option unavailable/);
    assert.equal(db.data.size,2);
   }
  }
 }
});

test("disabled delivery cannot reopen an unused order with or without a cart",async()=>{
 for(const cart of [undefined,oldCart]){
  const db=await oldCheckout();
  db.data.set("settings/shop_info",{homeDeliveryAvailable:false});
  await assert.rejects(startPaymentSession(db,env,"u",oldCart,never),/Delivery option unavailable/);
  const result=await review(db,cart);
  assert.equal(result.status,"superseded");
  assert.equal(result.clientKeyId,undefined);
  assert.equal((await pendingPaymentSession(db,env,"u")).status,"none");
 }
});

test("switch change during gateway creation withholds credentials",async()=>{
 const db=fakeDb();
 const result=await startPaymentSession(db,env,"u",input,async(...args)=>{
  db.data.set("settings/shop_info",{homeDeliveryAvailable:false});
  return gateway(...args);
 });
 assert.equal(result.status,"superseded");
 assert.equal(result.clientKeyId,undefined);
 assert.equal((await pendingPaymentSession(db,env,"u")).status,"none");
});

test("disabling fulfillment does not block reconciliation of a captured payment",async()=>{
 const db=fakeDb();
 await startPaymentSession(db,env,"u",input,gateway);
 db.data.set("settings/shop_info",{homeDeliveryAvailable:false,pickupAvailable:false});
 assert.equal((await recoverTestPayment(db,env,"u",input.sessionId,deps)).status,"fulfilled");
 assert.equal(db.data.get("products/p").stock,3);
});

test('online quote and fulfilled order do not copy or truncate inline images', async () => {
 const db=fakeDb(), inline='data:image/jpeg;base64,'+'A'.repeat(32544);
 Object.assign(db.data.get('products/p'),{imageUrl:inline,images:[inline]});
 await capture(db);
 assert.equal(db.data.get('paymentSessions/'+input.sessionId).order.items[0].imageUrl,'');
 const result=await fulfillCapturedTestOrder(db,env,'u',input);
 const order=db.data.get('orders/'+result.orderId);
 assert.equal(order.items[0].imageUrl,'');
 assert.equal(order.total,200);
 assert.equal(order.paymentStatus,'Paid');
 assert.equal(db.data.get('products/p').imageUrl,inline);
 assert.equal(db.data.get('products/p').stock,3);
});

test('online quote preserves an entire short URL; old truncated quotes are sanitized on fulfillment',async()=>{
 const url='https://example.com/cover.jpg?token=full%2Fvalue';
 const db=fakeDb();
 db.data.get('products/p').images=[url];
 await capture(db);
 const item=db.data.get('paymentSessions/'+input.sessionId).order.items[0];
 assert.equal(item.imageUrl,url);
 // Simulate a legacy payment session, created before this fix.
 item.imageUrl=('data:image/jpeg;base64,'+'A'.repeat(32544)).slice(0,2000);
 const result=await fulfillCapturedTestOrder(db,env,'u',input);
 assert.equal(db.data.get('orders/'+result.orderId).items[0].imageUrl,url);
 assert.equal(db.data.get('products/p').stock,3);
 await fulfillCapturedTestOrder(db,env,'u',input);
 assert.equal(db.data.get('products/p').stock,3);
});

test("online fulfillment keeps the alternate number and protects existing session details",async()=>{
 const db=fakeDb(),checkout={...input,alternatePhone:"9876543210"};
 await startPaymentSession(db,env,"u",checkout,gateway);
 await assert.rejects(startPaymentSession(db,env,"u",input,never),e=>!(e instanceof NewQuoteChanged)&&e.message==="Checkout total changed");
 await recordCapturedPayment(db,env,"u",{sessionId:input.sessionId,paymentId:"pay_Test123"},verified);
 const result=await fulfillCapturedTestOrder(db,env,"u",input);
 const order=db.data.get("orders/"+result.orderId);
 assert.equal(order.phone,input.phone);
 assert.equal(order.alternatePhone,checkout.alternatePhone);
});
test("offsetting price changes need review before starting a payment",async()=>{
 const db=fakeDb();
 db.data.set("products/q",{...db.data.get("products/p")});
 const checkout={...input,expectedAmountPaise:20000,items:[{id:"p",quantity:1,expectedPrice:90},{id:"q",quantity:1,expectedPrice:110}]};
 await assert.rejects(startPaymentSession(db,env,"u",checkout,never),NewQuoteChanged);
 await assert.rejects(startPaymentSession(db,env,"u",{...input,expectedAmountPaise:19900},never),NewQuoteChanged);
 await assert.rejects(startPaymentSession(db,env,"u",{...input,couponCode:"EXPIRED"},never),NewQuoteChanged);
 assert.equal(db.data.size,2);
 const updated={...checkout,items:checkout.items.map(i=>({...i,expectedPrice:100}))};
 assert.equal((await startPaymentSession(db,env,"u",updated,gateway)).status,"ready");
});
