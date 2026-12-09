import {fields,unpack} from "./firestore.js";
import {isStoreOwner} from "./orders.js";
import {isTestPayment,assertRazorpayTestConfig,createTestFullRefund,findTestFullRefund} from "./razorpay.js";
const patch=(db,c,id,data)=>({update:{name:db.name(c,id),fields:fields(data)},updateMask:{fieldPaths:Object.keys(data)},currentDocument:{exists:true}});
function authorize(env,claims,id){
 assertRazorpayTestConfig(env);
 if(!isStoreOwner(claims)||typeof claims.sub!=="string"||!claims.sub)throw new Error("Verified store owner required");
 if(typeof id!=="string"||! /^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/.test(id))throw new Error("Invalid session");
}
async function load(get,id,env){
 const doc=await get("paymentSessions",id),s=unpack(doc);
 if(!doc||s.testMode!==isTestPayment(env)||!["fulfilled","captured_pending_fulfillment"].includes(s.status)||!/^pay_[A-Za-z0-9]+$/.test(s.paymentId||""))throw new Error("Captured test session required");
 const receipt=unpack(await get("paymentReceipts",s.paymentId));
 if(receipt.sessionId!==id||receipt.customerId!==s.customerId||receipt.amountPaise!==s.amountPaise||receipt.gatewayOrderId!==s.gatewayOrderId||receipt.currency!=="INR"||receipt.testMode!==isTestPayment(env)||!Number.isSafeInteger(s.amountPaise)||s.amountPaise<100||s.amountPaise>2147483647)throw new Error("Payment receipt conflict");
 let orderId="";
 if(s.status==="fulfilled"){
  orderId=(isTestPayment(env)?"TEST-RZP-":"RZP-")+id;
  const order=unpack(await get("orders",orderId));
  if(receipt.fulfilledOrderId!==orderId||order.testMode!==isTestPayment(env)||order.customerId!==s.customerId||order.paymentGatewayRef!==s.paymentId||order.paymentSessionId!==id||order.paidAmountPaise!==s.amountPaise||order.orderStatus!=="Cancelled"||order.status!=="Cancelled"||order.stockDeducted!==false)throw new Error("Cancel eligible order and restore stock before refund");
 }else if(receipt.fulfilledOrderId)throw new Error("Payment fulfillment conflict");
 return {s,orderId};
}
function response(r){return {sessionId:r.sessionId,refundId:r.refundId||"",amountPaise:r.amountPaise,status:r.status,testMode:r.testMode}}
async function save(db,env,claims,id,result){
 authorize(env,claims,id);
 return db.transaction(async get=>{
  const {s,orderId}=await load(get,id,env);
  const r=unpack(await get("paymentRefunds",s.paymentId));
  if(r.sessionId!==id||r.testMode!==isTestPayment(env)||r.paymentId!==s.paymentId||r.amountPaise!==s.amountPaise||!s.refundState||result.paymentId!==r.paymentId||result.amountPaise!==r.amountPaise||result.receipt!==r.receipt||!/^rfnd_[A-Za-z0-9]+$/.test(result.refundId||"")||!["pending","processed","failed"].includes(result.status))throw new Error("Refund record mismatch");
  if(r.refundId&&r.refundId!==result.refundId)throw new Error("Refund ID conflict");
  if(["processed","failed"].includes(r.status)){if(r.status!==result.status)throw new Error("Refund terminal status conflict");return {writes:[],result:response(r)}}
  const now=Date.now(),changes={refundId:result.refundId,status:result.status,updatedAt:now};
  const summary={refundId:result.refundId,refundState:result.status,refundAmountPaise:r.amountPaise,updatedAt:now};
  const writes=[patch(db,"paymentRefunds",r.paymentId,changes),patch(db,"paymentSessions",id,summary),patch(db,"paymentReceipts",r.paymentId,summary)];
  if(orderId)writes.push(patch(db,"orders",orderId,{...summary,paymentStatus:result.status==="processed"?"Refunded":result.status==="failed"?"Refund Failed":"Refund Pending"}));
  return {writes,result:response({...r,...changes})};
 });
}
export async function requestTestRefund(db,env,claims,id,create=createTestFullRefund){
 authorize(env,claims,id);
 const claim=await db.transaction(async get=>{
  const {s,orderId}=await load(get,id,env);
  const existing=await get("paymentRefunds",s.paymentId);
  if(existing){const r=unpack(existing);if(r.sessionId!==id||r.amountPaise!==s.amountPaise||r.testMode!==isTestPayment(env))throw new Error("Refund record conflict");return {writes:[],result:{fresh:false,r}}}
  if(s.refundState)throw new Error("Refund state conflict");
  const now=Date.now(),r={sessionId:id,paymentId:s.paymentId,customerId:s.customerId,amountPaise:s.amountPaise,receipt:"R-"+id,status:"creating",testMode:isTestPayment(env),requestedBy:claims.sub,createdAt:now,updatedAt:now};
  const summary={refundState:"creating",refundAmountPaise:r.amountPaise,updatedAt:now};
  const writes=[{update:{name:db.name("paymentRefunds",s.paymentId),fields:fields(r)},currentDocument:{exists:false}},patch(db,"paymentSessions",id,summary),patch(db,"paymentReceipts",s.paymentId,summary)];
  if(orderId)writes.push(patch(db,"orders",orderId,{...summary,paymentStatus:"Refund Pending"}));
  return {writes,result:{fresh:true,r}};
 });
 if(!claim.fresh)return response(claim.r);
 // Durable claim precedes external call; never repeat POST after a timeout.
 const r=claim.r,result=await create(env,r.paymentId,r.amountPaise,r.receipt);
 return save(db,env,claims,id,result);
}
export async function recoverTestRefund(db,env,claims,id,lookup=findTestFullRefund){
 authorize(env,claims,id);
 const r=await db.transaction(async get=>{
  const {s}=await load(get,id,env);
  const doc=await get("paymentRefunds",s.paymentId),r=unpack(doc);
  if(!doc||r.sessionId!==id||r.paymentId!==s.paymentId||r.amountPaise!==s.amountPaise||r.testMode!==isTestPayment(env))throw new Error("Refund not requested");
  return {writes:[],result:r};
 });
 if(["processed","failed"].includes(r.status))return response(r);
 const result=await lookup(env,r.paymentId,r.amountPaise,r.receipt);
 return result?save(db,env,claims,id,result):response(r);
}
