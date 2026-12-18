import test from "node:test";
import assert from "node:assert/strict";
import {createHmac,webcrypto} from "node:crypto";
import {createTestGatewayOrder,verifyTestGatewayPayment} from "./razorpay.js";
if(!globalThis.crypto)Object.defineProperty(globalThis,"crypto",{value:webcrypto});
const env={BACKEND_ENV:"staging",FIREBASE_PROJECT_ID:"sk-mobile-staging",STAGING_FIREBASE_PROJECT_ID:"sk-mobile-staging",FIRESTORE_DATABASE:"(default)",ENABLE_RAZORPAY_TEST:"true",RAZORPAY_KEY_ID:"rzp_test_Mock123",RAZORPAY_KEY_SECRET:"dummy-unit-test-secret"};
const session={gatewayOrderId:"order_Test123",amountPaise:500,currency:"INR"};
const sig=createHmac("sha256",env.RAZORPAY_KEY_SECRET).update("order_Test123|pay_Test123").digest("hex");
const payment={id:"pay_Test123",order_id:"order_Test123",amount:500,currency:"INR",status:"captured",captured:true};
const mock=data=>async()=>new Response(JSON.stringify(data));
const never=async()=>{assert.fail("Unexpected network call")};
test("test order creation uses server amount and returns only public key",async()=>{
 const order=await createTestGatewayOrder(env,500,"test_receipt",async(url,options)=>{
  assert.equal(url,"https://api.razorpay.com/v1/orders");
  assert.deepEqual(JSON.parse(options.body),{amount:500,currency:"INR",receipt:"test_receipt",partial_payment:false});
  assert.equal(options.redirect,"manual");
  return new Response(JSON.stringify({id:"order_Test123",amount:500,currency:"INR",receipt:"test_receipt",status:"created"}));
 });
 assert.equal(order.clientKeyId,env.RAZORPAY_KEY_ID);
 assert.equal(order.gatewayOrderId,session.gatewayOrderId);
 assert.ok(!JSON.stringify(order).includes(env.RAZORPAY_KEY_SECRET));
});
test("reject production, wrong Firebase project, live keys and disabled test mode",async()=>{
 for(const override of [{BACKEND_ENV:"production"},{FIREBASE_PROJECT_ID:"production"},{RAZORPAY_KEY_ID:"rzp_live_Mock123"},{ENABLE_RAZORPAY_TEST:"false"}])
  await assert.rejects(createTestGatewayOrder({...env,...override},500,"receipt",never),/configuration unavailable/);
});
test("reject invalid amount and malformed gateway response",async()=>{
 for(const amount of [0,-1,1.5,99,Infinity])await assert.rejects(createTestGatewayOrder(env,amount,"receipt",never),/Invalid trusted/);
 await assert.rejects(createTestGatewayOrder(env,500,"receipt",mock({id:"order_Test123",amount:1,currency:"INR"})),/Unexpected gateway/);
});
test("verify signature and captured payment",async()=>{
 const result=await verifyTestGatewayPayment(env,session,payment.id,sig,mock(payment));
 assert.equal(result.status,"captured");assert.equal(result.testMode,true);
});
test("reject forged signature without API call",async()=>{
 await assert.rejects(verifyTestGatewayPayment(env,session,payment.id,"0".repeat(64),never),/Invalid payment signature/);
});
test("reject uncaptured or mismatched payment",async()=>{
 for(const change of [{amount:1},{currency:"USD"},{order_id:"order_Other"},{status:"authorized"},{captured:false},{id:"pay_Other"}])
  await assert.rejects(verifyTestGatewayPayment(env,session,payment.id,sig,mock({...payment,...change})),/not confirmed captured/);
});

import {findGatewayOrderByReceipt} from "./razorpay.js";
test("receipt reconciliation uses GET and validates matching order",async()=>{
 const s={receipt:"test_receipt",amountPaise:500,currency:"INR"};
 const match={id:"order_Test123",receipt:s.receipt,amount:500,currency:"INR",status:"created"};
 assert.deepEqual(await findGatewayOrderByReceipt(env,s,async(url,options)=>{assert.equal(options.method,"GET");assert.equal(new URL(url).searchParams.get("receipt"),s.receipt);return new Response(JSON.stringify({items:[match]}))}),match);
 assert.equal(await findGatewayOrderByReceipt(env,s,mock({items:[]})),null);
 await assert.rejects(findGatewayOrderByReceipt(env,s,mock({items:[match,match]})),/Multiple/);
 await assert.rejects(findGatewayOrderByReceipt(env,s,mock({items:[{...match,amount:1}]})),/mismatch/);
});

test("Workers-compatible redirect handling never follows redirect or retries order creation",async()=>{
 let calls=0;
 await assert.rejects(createTestGatewayOrder(env,500,"test_receipt",async(url,options)=>{
  calls++;assert.equal(options.redirect,"manual");
  return new Response(null,{status:302,headers:{Location:"https://example.invalid/"}});
 }),/redirect rejected/);
 assert.equal(calls,1);
});

import {listOrderPayments} from "./razorpay.js";
test("payment lookup distinguishes no attempts from incomplete responses and uncaptured payments",async()=>{
 const list=data=>listOrderPayments(env,session.gatewayOrderId,mock(data));
 assert.deepEqual(await list({count:0,items:[]}),[]);
 const attempt={...payment,status:"authorized",captured:false};
 assert.deepEqual(await list({count:1,items:[attempt]}),[attempt]);
 for(const bad of [{count:1,items:[]},{items:[]},{count:1,items:[{...attempt,order_id:"order_Other"}]}])
  await assert.rejects(list(bad),/Invalid gateway payments response/);
});
