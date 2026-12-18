// Server-only Razorpay adapter. Deliberately not exposed as a public route yet.
// Caller must supply trusted, persisted order amounts and order IDs.
export const isTestPayment=env=>env.BACKEND_ENV!=="production";
export function assertRazorpayTestConfig(env) {
  if (!isTestPayment(env)) {
    if(env.FIREBASE_PROJECT_ID!=="gen-lang-client-0232823199" ||
       env.FIRESTORE_DATABASE!=="ai-studio-android-skmobile-a123a057-9048-4d09-88d8-cfb38e18df87" ||
       env.ENABLE_RAZORPAY_LIVE_API!=="true" ||
       !/^rzp_live_[A-Za-z0-9]+$/.test(env.RAZORPAY_KEY_ID||"") ||
       typeof env.RAZORPAY_KEY_SECRET!=="string" || !env.RAZORPAY_KEY_SECRET.length)
      throw new Error("Razorpay live configuration unavailable");
    return {id:env.RAZORPAY_KEY_ID,secret:env.RAZORPAY_KEY_SECRET};
  }
  if (env.BACKEND_ENV === "production" || env.FIREBASE_PROJECT_ID !== "sk-mobile-staging" ||
      env.STAGING_FIREBASE_PROJECT_ID !== "sk-mobile-staging" || env.FIRESTORE_DATABASE !== "(default)" ||
      env.ENABLE_RAZORPAY_TEST !== "true" || !/^rzp_test_[A-Za-z0-9]+$/.test(env.RAZORPAY_KEY_ID || "") ||
      typeof env.RAZORPAY_KEY_SECRET !== "string" || !env.RAZORPAY_KEY_SECRET.length)
    throw new Error("Razorpay test configuration unavailable");
  return {id:env.RAZORPAY_KEY_ID, secret:env.RAZORPAY_KEY_SECRET};
}
const validId=(v,prefix)=>typeof v==="string" && new RegExp("^"+prefix+"_[A-Za-z0-9]{1,80}$").test(v);
const validAmount=v=>Number.isSafeInteger(v) && v>=100 && v<=2147483647;
async function api(env,path,body,transport=fetch) {
  const {id,secret}=assertRazorpayTestConfig(env);
  let response;
  try { response=await transport("https://api.razorpay.com/v1/"+path,{
    method:body===undefined?"GET":"POST",
    // Older Workers compatibility dates do not support redirect:"error".
    // Manual mode plus explicit rejection prevents forwarding credentials.
    redirect:"manual",
    headers:{Authorization:"Basic "+btoa(id+":"+secret),"Content-Type":"application/json"},
    ...(body===undefined?{}:{body:JSON.stringify(body)})
  }); } catch { throw new Error("Razorpay transport failed"); }
  if(response.status>=300&&response.status<400)throw new Error("Razorpay redirect rejected");
  if(!response.ok){
    // Never log credentials, raw gateway errors, request bodies or customer details.
    let category="unclassified";
    try {
      const error=(await response.json())?.error;
      const description=typeof error?.description==="string"?error.description.toLowerCase():"";
      if(/authenticat|api key|key\/secret|invalid credentials/.test(description))category="authentication";
      else if(/live mode|activat|not enabled|not allowed/.test(description))category="merchant_restriction";
      else if(/duplicate|already been processed/.test(description))category="duplicate_receipt";
      else if(/amount|currency|receipt/.test(description))category="validation";
    }catch{}
    console.warn(JSON.stringify({event:"razorpay_api_rejected",operation:path==="orders"?"create_order":path.startsWith("orders?")?"lookup_orders":"gateway_operation",httpStatus:response.status,category}));
    throw new Error("Razorpay request failed ("+response.status+")");
  }
  try { return await response.json(); } catch { throw new Error("Razorpay response invalid"); }
}
export async function createTestGatewayOrder(env, trustedAmountPaise, receipt, transport=fetch) {
  const {id}=assertRazorpayTestConfig(env);
  if(!validAmount(trustedAmountPaise) || typeof receipt!=="string" || !/^[A-Za-z0-9_-]{1,40}$/.test(receipt))
    throw new Error("Invalid trusted order amount or receipt");
  const result=await api(env,"orders",{amount:trustedAmountPaise,currency:"INR",receipt,partial_payment:false},transport);
  if(!validId(result.id,"order") || result.amount!==trustedAmountPaise || result.currency!=="INR" ||
      result.receipt!==receipt || result.status!=="created")throw new Error("Unexpected gateway order");
  return {gatewayOrderId:result.id,amountPaise:trustedAmountPaise,currency:"INR",clientKeyId:id,provider:"RAZORPAY"};
}
export async function verifyTestGatewayPayment(env, trustedOrder, paymentId, signature, transport=fetch) {
  const {secret}=assertRazorpayTestConfig(env);
  if(!validId(trustedOrder?.gatewayOrderId,"order") || !validAmount(trustedOrder.amountPaise) ||
     trustedOrder.currency!=="INR" || !validId(paymentId,"pay") || typeof signature!=="string" ||
     !/^[a-fA-F0-9]{64}$/.test(signature))throw new Error("Invalid payment verification input");
  const encoder=new TextEncoder();
  const key=await crypto.subtle.importKey("raw",encoder.encode(secret),{name:"HMAC",hash:"SHA-256"},false,["verify"]);
  const bytes=Uint8Array.from(signature.match(/../g),v=>parseInt(v,16));
  const valid=await crypto.subtle.verify("HMAC",key,bytes,encoder.encode(trustedOrder.gatewayOrderId+"|"+paymentId));
  if(!valid)throw new Error("Invalid payment signature");
  return fetchCapturedTestPayment(env,trustedOrder,paymentId,transport);
}
export async function fetchCapturedTestPayment(env,trustedOrder,paymentId,transport=fetch){
  assertRazorpayTestConfig(env);
  if(!validId(trustedOrder?.gatewayOrderId,"order")||!validAmount(trustedOrder.amountPaise)||trustedOrder.currency!=="INR"||!validId(paymentId,"pay"))throw new Error("Invalid payment recovery input");
  const payment=await api(env,"payments/"+paymentId,undefined,transport);
  if(payment.id!==paymentId || payment.order_id!==trustedOrder.gatewayOrderId ||
     payment.amount!==trustedOrder.amountPaise || payment.currency!=="INR" ||
     payment.status!=="captured" || payment.captured!==true || Number(payment.amount_refunded||0)!==0)
    throw new Error("Payment not confirmed captured for this order");
  return {gatewayOrderId:trustedOrder.gatewayOrderId,paymentId,amountPaise:payment.amount,currency:"INR",status:"captured",testMode:isTestPayment(env)};
}

export async function fetchTestOrderForRecovery(env,orderId,transport=fetch){
  if(!validId(orderId,"order"))throw new Error("Invalid gateway order");
  const order=await api(env,"orders/"+orderId,undefined,transport);
  if(order.id!==orderId||order.currency!=="INR"||!validAmount(order.amount)||typeof order.receipt!=="string")throw new Error("Invalid gateway order response");
  return order;
}
export async function listOrderPayments(env,orderId,transport=fetch){
  if(!validId(orderId,"order"))throw new Error("Invalid gateway order");
  const result=await api(env,"orders/"+orderId+"/payments",undefined,transport);
  if(!Array.isArray(result.items)||result.count!==result.items.length||
     result.items.some(p=>p?.order_id!==orderId||!validId(p.id,"pay")))
    throw new Error("Invalid gateway payments response");
  // An uncaptured attempt can still be in flight. It is not an unused order.
  return result.items;
}

function validateRefund(r,paymentId,amount,receipt){
 if(!validId(r?.id,"rfnd")||r.payment_id!==paymentId||r.amount!==amount||r.currency!=="INR"||r.receipt!==receipt||!["pending","processed","failed"].includes(r.status))throw new Error("Unexpected refund response");
 return {refundId:r.id,paymentId,amountPaise:amount,receipt,status:r.status};
}
export async function createTestFullRefund(env,paymentId,amount,receipt,transport=fetch){
 assertRazorpayTestConfig(env);
 if(!validId(paymentId,"pay")||!validAmount(amount)||typeof receipt!=="string"||! /^[A-Za-z0-9_-]{1,40}$/.test(receipt))throw new Error("Invalid refund request");
 const r=await api(env,"payments/"+paymentId+"/refund",{amount,receipt,speed:"normal"},transport);
 return validateRefund(r,paymentId,amount,receipt);
}
export async function findTestFullRefund(env,paymentId,amount,receipt,transport=fetch){
 assertRazorpayTestConfig(env);
 if(!validId(paymentId,"pay")||!validAmount(amount)||typeof receipt!=="string"||! /^[A-Za-z0-9_-]{1,40}$/.test(receipt))throw new Error("Invalid refund lookup");
 const result=await api(env,"payments/"+paymentId+"/refunds?count=100",undefined,transport);
 if(!Array.isArray(result.items))throw new Error("Invalid refund lookup response");
 const matches=result.items.filter(r=>r.receipt===receipt);
 if(matches.length>1)throw new Error("Multiple refunds require reconciliation");
 return matches.length?validateRefund(matches[0],paymentId,amount,receipt):null;
}

/** Read-only lookup; never recreate an order based on an ambiguous POST response. */
export async function findGatewayOrderByReceipt(env,session,transport=fetch){
  if(typeof session?.receipt!=="string"||! /^[A-Za-z0-9_-]{1,40}$/.test(session.receipt)||!validAmount(session.amountPaise)||session.currency!=="INR")throw new Error("Invalid stored receipt");
  const result=await api(env,"orders?count=100&receipt="+encodeURIComponent(session.receipt),undefined,transport);
  if(!Array.isArray(result.items)||result.items.length>=100)throw new Error("Receipt lookup incomplete");
  const matches=result.items.filter(o=>o.receipt===session.receipt);
  if(matches.length>1)throw new Error("Multiple gateway orders require reconciliation");
  if(!matches.length)return null;
  const order=matches[0];
  if(!validId(order.id,"order")||order.amount!==session.amountPaise||order.currency!=="INR"||!["created","attempted","paid"].includes(order.status))throw new Error("Gateway receipt mismatch");
  return order;
}
