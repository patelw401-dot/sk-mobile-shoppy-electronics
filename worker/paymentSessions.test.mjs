import test from "node:test";
import assert from "node:assert/strict";
import {fields,unpack} from "./firestore.js";
import {startPaymentSession,recordCapturedPayment} from "./paymentSessions.js";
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
 await startPaymentSession(db,env,"u",other,gateway);
 await recordCapturedPayment(db,env,"u",{sessionId:input.sessionId,paymentId:"pay_Test123"},verified);
 await assert.rejects(recordCapturedPayment(db,env,"u",{sessionId:other.sessionId,paymentId:"pay_Test123"},verified),/conflict/);
});
test("coupon price comes from stored active offer and product, not customer amount",async()=>{
 const db=fakeDb();db.data.set("settings/offer_banners",{banners:[{id:"offer1",active:true,startsAt:0,endsAt:0,action:"PRODUCT",couponCode:"SAVE10",couponPercent:10,productIds:["p"]}]});
 await assert.rejects(startPaymentSession(db,env,"u",{...input,couponCode:"SAVE10",offerExpectedTotal:1},never));
 const result=await startPaymentSession(db,env,"u",{...input,couponCode:"SAVE10",offerExpectedTotal:180},gateway);
 assert.equal(result.amountPaise,18000);
});
