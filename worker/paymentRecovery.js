import {requireActiveCustomer} from "./customerBlocks.js";
import {unpack,fields} from "./firestore.js";
import {paymentMethods,allowedDelivery,onlineDisabled} from "./paymentMethods.js";
import {isTestPayment,assertRazorpayTestConfig,fetchCapturedTestPayment,fetchTestOrderForRecovery,listOrderPayments,findGatewayOrderByReceipt} from "./razorpay.js";
import {recordCapturedPayment,fulfillCapturedTestOrder,reviewUnusedCheckout} from "./paymentSessions.js";

const validSession=id=>typeof id==="string"&&/^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/.test(id);
async function readSession(db,id){
 if(!validSession(id))throw new Error("Invalid checkout ID");
 return db.transaction(async get=>{const doc=await get("paymentSessions",id);if(!doc)throw new Error("Payment session unavailable");return {writes:[],result:unpack(doc)}});
}
export async function verifyWebhookSignature(env,raw,signature){
 assertRazorpayTestConfig(env);
 if(typeof env.RAZORPAY_WEBHOOK_SECRET!=="string"||env.RAZORPAY_WEBHOOK_SECRET.length<16||env.RAZORPAY_WEBHOOK_SECRET===env.RAZORPAY_KEY_SECRET)throw new Error("Webhook configuration unavailable");
 if(!(raw instanceof Uint8Array)||raw.byteLength>65536||typeof signature!=="string"||! /^[a-fA-F0-9]{64}$/.test(signature))return false;
 const key=await crypto.subtle.importKey("raw",new TextEncoder().encode(env.RAZORPAY_WEBHOOK_SECRET),{name:"HMAC",hash:"SHA-256"},false,["verify"]);
 return crypto.subtle.verify("HMAC",key,Uint8Array.from(signature.match(/../g),v=>parseInt(v,16)),raw);
}
export async function recoverTestPayment(db,env,uid,id,deps={},checkout,releaseForCod=false){
 assertRazorpayTestConfig(env);
 if(!validSession(id)||typeof uid!=="string"||! /^[\w-]{1,128}$/.test(uid))throw new Error("Invalid checkout ID");
 let s=await db.transaction(async get=>{
  const doc=await get("paymentSessions",id);
  if(doc)return {writes:[],result:unpack(doc)};
  // Close the unused client ID before allowing it to be cleared.
  const session={id,customerId:uid,testMode:isTestPayment(env),status:"abandoned",createdAt:Date.now()};
  return {writes:[{update:{name:db.name("paymentSessions",id),fields:fields(session)},currentDocument:{exists:false}}],result:session};
 });
 if(s.customerId!==uid||s.testMode!==isTestPayment(env))throw new Error("Payment session unavailable");
 if(s.status==="abandoned")return {sessionId:id,status:"abandoned",testMode:isTestPayment(env)};
 if(s.status==="fulfilled"||s.status==="captured_pending_fulfillment")return fulfillCapturedTestOrder(db,env,uid,{sessionId:id});
 if(s.status==="creating"){
  // A successful lookup can recover an order without issuing another POST.
  const gatewayOrder=await (deps.find||findGatewayOrderByReceipt)(env,s);
  if(!gatewayOrder){
   console.info(JSON.stringify({event:"razorpay_creating_reconciliation",result:"no_matching_order",testMode:isTestPayment(env)}));
   // One explicitly selected live pilot session only. No automatic unlock on a timeout.
   if(!isTestPayment(env)&&env.ENABLE_RAZORPAY_LIVE_CHECKOUT==="false"&&env.RAZORPAY_RECONCILE_SESSION_ID===id){
    const result=await db.transaction(async get=>{
     const current=unpack(await get("paymentSessions",id));
     const lock=unpack(await get("paymentCustomerLocks","live-"+uid));
     const order=await get("orders","RZP-"+id);
     if(current.customerId!==uid||current.testMode!==false||current.status!=="creating"||current.id!==id||current.receipt!==id||current.amountPaise!==s.amountPaise||current.currency!=="INR"||current.amountPaise<100||current.amountPaise>1000||current.gatewayOrderId||current.paymentId||current.capturedAt||current.refundState||order||lock.sessionId!==id||lock.customerId!==uid||lock.testMode!==false||!Number.isSafeInteger(current.updatedAt)||Date.now()-current.updatedAt<60*60*1000)throw new Error("Session not eligible for approved abandonment");
     const changes={status:"abandoned",abandonReason:"approved_no_matching_gateway_order",abandonedAt:Date.now(),updatedAt:Date.now()};
     return {writes:[{update:{name:db.name("paymentSessions",id),fields:fields(changes)},updateMask:{fieldPaths:Object.keys(changes)},currentDocument:{exists:true}}],result:{sessionId:id,status:"abandoned",testMode:false}};
    });
    console.info(JSON.stringify({event:"razorpay_creating_reconciliation",result:"approved_abandoned",testMode:false}));
    return result;
   }
   return {sessionId:id,status:"creating",reason:"no_matching_gateway_order",testMode:isTestPayment(env)};
  }
  if(gatewayOrder.receipt!==s.receipt||gatewayOrder.amount!==s.amountPaise||gatewayOrder.currency!=="INR"||!/^order_[A-Za-z0-9]{1,80}$/.test(gatewayOrder.id||""))throw new Error("Gateway session mismatch");
  s=await db.transaction(async get=>{
   const current=unpack(await get("paymentSessions",id));
   if(current.customerId!==uid||current.testMode!==isTestPayment(env)||current.receipt!==s.receipt||current.amountPaise!==s.amountPaise)throw new Error("Session changed");
   if(current.status!=="creating"){
    if(current.gatewayOrderId!==gatewayOrder.id)throw new Error("Gateway order conflict");
    return {writes:[],result:current};
   }
   if(current.gatewayOrderId&&current.gatewayOrderId!==gatewayOrder.id)throw new Error("Gateway order conflict");
   const changes={gatewayOrderId:gatewayOrder.id,status:"ready",updatedAt:Date.now()};
   return {writes:[{update:{name:db.name("paymentSessions",id),fields:fields(changes)},updateMask:{fieldPaths:Object.keys(changes)},currentDocument:{exists:true}}],result:{...current,...changes}};
  });
  if(s.status==="fulfilled"||s.status==="captured_pending_fulfillment")return fulfillCapturedTestOrder(db,env,uid,{sessionId:id});
 }
 if(!["ready","superseded"].includes(s.status))throw new Error("Payment session not ready");
 const list=deps.list||listOrderPayments,verify=deps.verify||fetchCapturedTestPayment;
 const attempts=await list(env,s.gatewayOrderId);
 const ids=attempts.filter(p=>p.status==="captured"&&p.captured===true).map(p=>p.id);
 if(!ids.length){
  const state={sessionId:id,testMode:isTestPayment(env)};
  if(attempts.length)return {...state,status:"payment_pending"};
  if(s.status==="superseded")return {...state,status:"superseded"};
  const canResume=isTestPayment(env)||env.ENABLE_RAZORPAY_LIVE_CHECKOUT==="true";
  if(releaseForCod){
   if(s.id!==id||checkout!==undefined)throw new Error("Invalid checkout");
   const order=await (deps.lookup||fetchTestOrderForRecovery)(env,s.gatewayOrderId);
   return reviewUnusedCheckout(db,env,uid,s,undefined,order,true);
  }
  if(checkout!==undefined){
   if(!canResume||s.id!==id||!checkout||!Array.isArray(checkout.items))throw new Error("Invalid checkout");
   const order=await (deps.lookup||fetchTestOrderForRecovery)(env,s.gatewayOrderId);
   return reviewUnusedCheckout(db,env,uid,s,checkout,order);
  }
  const methods=await db.transaction(async get=>{
   await requireActiveCustomer(get,uid);
   return {writes:[],result:await paymentMethods(get)};
  });
  if(!methods.online)return onlineDisabled(id,isTestPayment(env));
  if(!allowedDelivery(s.order?.deliveryMethod,methods)){
   const order=await (deps.lookup||fetchTestOrderForRecovery)(env,s.gatewayOrderId);
   return reviewUnusedCheckout(db,env,uid,s,undefined,order);
  }
  return {sessionId:id,status:"ready",testMode:isTestPayment(env),amountPaise:s.amountPaise,currency:"INR",items:(s.order?.items||[]).map(i=>({name:i.name,quantity:i.quantity})),...(canResume?{gatewayOrderId:s.gatewayOrderId,clientKeyId:env.RAZORPAY_KEY_ID}:{})};
 }
 if(ids.length!==1)throw new Error("Multiple captured payments require reconciliation");
 await recordCapturedPayment(db,env,uid,{sessionId:id,paymentId:ids[0]},(e,t,p)=>verify(e,t,p));
 return fulfillCapturedTestOrder(db,env,uid,{sessionId:id});
}
export async function handleTestWebhook(db,env,raw,signature,deps={}){
 if(!await verifyWebhookSignature(env,raw,signature))throw new Error("Invalid webhook signature");
 const event=JSON.parse(new TextDecoder("utf-8",{fatal:true}).decode(raw));
 if(event.event!=="payment.captured")return {ignored:true};
 const p=event.payload?.payment?.entity;
 if(!p||!/^pay_[A-Za-z0-9]{1,80}$/.test(p.id||"")||!/^order_[A-Za-z0-9]{1,80}$/.test(p.order_id||""))throw new Error("Invalid webhook event");
 const lookup=deps.lookup||fetchTestOrderForRecovery,verify=deps.verify||fetchCapturedTestPayment;
 const gatewayOrder=await lookup(env,p.order_id);
 if(gatewayOrder.id!==p.order_id)throw new Error("Gateway order mismatch");
 const id=gatewayOrder.receipt,s=await readSession(db,id);
 if(s.testMode!==isTestPayment(env)||s.amountPaise!==gatewayOrder.amount||gatewayOrder.currency!=="INR"||s.receipt!==id)throw new Error("Gateway session mismatch");
 if(s.status==="creating"){
  // Recover a lost create-order response only after independent captured-payment verification.
  await verify(env,{gatewayOrderId:p.order_id,amountPaise:s.amountPaise,currency:"INR"},p.id);
  await db.transaction(async get=>{
   const current=unpack(await get("paymentSessions",id));
   if(current.customerId!==s.customerId||current.amountPaise!==s.amountPaise||current.receipt!==id||current.testMode!==isTestPayment(env))throw new Error("Session changed");
   if(current.status!=="creating"){
    if(current.gatewayOrderId!==p.order_id)throw new Error("Gateway session mismatch");
    return {writes:[],result:null};
   }
   const changes={gatewayOrderId:p.order_id,status:"ready",updatedAt:Date.now()};
   return {writes:[{update:{name:db.name("paymentSessions",id),fields:fields(changes)},updateMask:{fieldPaths:Object.keys(changes)},currentDocument:{exists:true}}],result:null};
  });
 }else if(s.gatewayOrderId!==p.order_id)throw new Error("Gateway session mismatch");
 await recordCapturedPayment(db,env,s.customerId,{sessionId:id,paymentId:p.id},(e,t,paymentId)=>verify(e,t,paymentId));
 return fulfillCapturedTestOrder(db,env,s.customerId,{sessionId:id});
}
