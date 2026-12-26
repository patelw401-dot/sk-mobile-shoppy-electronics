import {CustomerBlocked} from "./customerBlocks.js";
import {isTestPayment,assertRazorpayTestConfig} from "./razorpay.js";
import {startPaymentSession,recordCapturedPayment,fulfillCapturedTestOrder,pendingPaymentSession} from "./paymentSessions.js";
import {recoverTestPayment,handleTestWebhook,verifyWebhookSignature} from "./paymentRecovery.js";
import {requestTestRefund,recoverTestRefund} from "./paymentRefunds.js";
import {verifyFirebaseToken} from "./auth.js";
import {firestore} from "./firestore.js";
import {onlineEnabled} from "./paymentMethods.js";
import {isStoreOwner,cancelOrder,StatusError} from "./orders.js";
export const paymentPaths=["/payments/test/start","/payments/test/verify","/payments/test/recover","/payments/test/refund","/payments/test/refund-status","/payments/test/webhook","/payments/live/start","/payments/live/verify","/payments/live/recover","/payments/live/refund","/payments/live/refund-status","/payments/live/webhook","/payments/test/availability","/payments/live/availability","/payments/live/pending","/payments/test/pending","/payments/live/cancel","/payments/test/cancel"];
async function readLimited(request){
 const reader=request.body?.getReader();
 if(!reader)throw new Error("Missing request body");
 const chunks=[];let length=0;
 try{while(true){const {done,value}=await reader.read();if(done)break;length+=value.byteLength;if(length>65536){await reader.cancel();throw new Error("Body too large");}chunks.push(value);}}finally{reader.releaseLock();}
 const raw=new Uint8Array(length);let offset=0;for(const c of chunks){raw.set(c,offset);offset+=c.length;}return raw;
}
// Log only fixed codes; never emit raw exceptions, tokens, IDs or order data.
export function paymentDiagnostic(error){
 const message=typeof error?.message==="string"?error.message:"";
 const gateway=/^Razorpay request failed \(([1-5][0-9]{2})\)$/.exec(message);
 if(gateway)return {category:"gateway_http",upstreamStatus:Number(gateway[1])};
 const firestore=/^Firestore request failed: ([1-5][0-9]{2})$/.exec(message);
 if(firestore)return {category:"firestore_http",upstreamStatus:Number(firestore[1])};
 const known={
  "Invalid stored receipt":"invalid_stored_receipt",
  "Receipt lookup incomplete":"receipt_lookup_incomplete",
  "Multiple gateway orders require reconciliation":"multiple_gateway_orders",
  "Gateway receipt mismatch":"gateway_receipt_mismatch",
  "Gateway session mismatch":"gateway_session_mismatch",
  "Gateway order conflict":"gateway_order_conflict",
  "Session changed":"session_changed",
  "Payment session unavailable":"session_unavailable",
  "Payment session not ready":"session_not_ready",
  "Invalid checkout ID":"invalid_checkout_id",
  "Invalid gateway payments response":"gateway_payments_response",
  "Invalid gateway order":"invalid_gateway_order",
  "Unexpected gateway order":"unexpected_gateway_order",
  "Payment session requires reconciliation; do not retry gateway creation":"creating_lock",
  "Existing payment requires reconciliation":"customer_lock",
  "Checkout total changed":"checkout_total_changed",
  "Invalid checkout":"invalid_checkout",
  "Invalid identifier":"invalid_identifier",
  "Invalid quantity":"invalid_quantity",
  "Invalid total":"invalid_total",
  "Phone sales — Coming Soon":"phone_sales_disabled",
  "Checkout exceeds ₹10; update your app for public checkout":"old_checkout_version",
  "Unexpected gateway session":"unexpected_gateway_session",
  "Payment session state changed":"payment_session_state_changed",
  "Unexpected verified payment":"unexpected_verified_payment",
  "Payment state conflict":"payment_state_conflict",
  "Server authentication unavailable":"server_auth_unavailable",
  "Server credentials unavailable":"server_credentials_unavailable",
  "Session not eligible for approved abandonment":"abandonment_not_approved",
  "Product unavailable":"product_unavailable",
  "Unsupported field":"firestore_encoding",
  "Razorpay transport failed":"gateway_transport",
  "Razorpay response invalid":"gateway_response_invalid"
 };
 return {category:Object.hasOwn(known,message)?known[message]:"unclassified"};
}
export async function paymentRoute(request,env,reply,deps={}){
 const path=new URL(request.url).pathname;
 try{assertRazorpayTestConfig(env);if(isTestPayment(env)?(!path.startsWith("/payments/test/")||env.ENABLE_STAGING_ORDERS!=="true"||env.ENABLE_RAZORPAY_TEST_API!=="true"):(!path.startsWith("/payments/live/")||env.ENABLE_PRODUCTION_ORDERS!=="true"))throw new Error("Disabled");}catch{return reply({error:"Test payment API disabled"},503);}
 if(request.method!=="POST")return reply({error:"Method not allowed"},405);
 const openDb=deps.firestore||firestore;
 if(path.endsWith("/webhook")){
  let raw;try{raw=await readLimited(request);}catch{return reply({error:"Invalid request body"},400);}
  const signature=request.headers.get("X-Razorpay-Signature");
  try{
   if(!await verifyWebhookSignature(env,raw,signature)){
    const category=!signature?"signature_missing":! /^[a-fA-F0-9]{64}$/.test(signature)?"signature_format":"signature_mismatch";
    console.warn(JSON.stringify({event:"payment_webhook_rejected",category,testMode:isTestPayment(env)}));
    return reply({error:"Invalid signature"},401);
   }
  }catch{
   console.warn(JSON.stringify({event:"payment_webhook_rejected",category:"webhook_configuration",testMode:isTestPayment(env)}));
   return reply({error:"Webhook unavailable"},503);
  }
  try{const db=await openDb(env);await handleTestWebhook(db,env,raw,signature);return reply({received:true});}
  catch(error){
   console.warn(JSON.stringify({event:"payment_webhook_processing_failed",...paymentDiagnostic(error),testMode:isTestPayment(env)}));
   return reply({error:"Webhook processing incomplete"},503);
  }
 }
 let claims;try{claims=await (deps.auth||verifyFirebaseToken)(request,env);if(!claims?.sub)throw new Error("Missing subject");}catch{return reply({error:"Authentication failed"},401);}
 if(isStoreOwner(claims)&&path.endsWith("/start"))return reply({error:"Admin accounts cannot place customer orders"},403);
 if(!isTestPayment(env)&&path.endsWith("/start")&&env.ENABLE_RAZORPAY_LIVE_CHECKOUT!=="true")return reply({error:"Live checkout disabled"},503);
 if(path.includes("/refund")&&!isStoreOwner(claims))return reply({error:"Verified store owner required"},403);
 // Staging and the live pilot remain allowlisted; public live checkout still requires Firebase authentication.
 if((isTestPayment(env)||env.ENABLE_RAZORPAY_PUBLIC_CHECKOUT!=="true")&&!path.includes("/refund")&&!(path.endsWith("/cancel")&&isStoreOwner(claims))&&!String((isTestPayment(env)?env.RAZORPAY_TEST_UIDS:env.RAZORPAY_LIVE_UIDS)||"").split(",").map(x=>x.trim()).filter(Boolean).includes(claims.sub))return reply({error:"Test customer not approved"},403);
 let input;try{input=JSON.parse(new TextDecoder("utf-8",{fatal:true}).decode(await readLimited(request)));if(!input||typeof input!=="object"||Array.isArray(input))throw new Error("Invalid input");}catch{return reply({error:"Invalid request body"},400);}
 let stage="open_db";
 try{
  const db=await openDb(env);let data;
  stage="operation";
  if(path.endsWith("/availability")){
   const checkoutEnabled=(isTestPayment(env)||env.ENABLE_RAZORPAY_LIVE_CHECKOUT==="true")&&await onlineEnabled(db);
   data={testMode:isTestPayment(env),checkoutEnabled,publicCheckout:!isTestPayment(env)&&env.ENABLE_RAZORPAY_PUBLIC_CHECKOUT==="true"};
  }
  else if(path.endsWith("/cancel")){
   const prefix=isTestPayment(env)?"TEST-RZP-":"RZP-";
   if(typeof input.orderId!=="string"||!input.orderId.startsWith(prefix)||! /^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/.test(input.orderId.slice(prefix.length)))throw new Error("Invalid online order");
   data={...await cancelOrder(db,claims.sub,input,claims),testMode:isTestPayment(env)};
  }
  else if(path.endsWith("/pending"))data=await pendingPaymentSession(db,env,claims.sub);
  else if(path.endsWith("/start"))data=await startPaymentSession(db,env,claims.sub,input);
  else if(path.endsWith("/verify")){await recordCapturedPayment(db,env,claims.sub,input);data=await fulfillCapturedTestOrder(db,env,claims.sub,input);}
  else if(path.endsWith("/recover")){
   if(input.checkout!==undefined&&isStoreOwner(claims))return reply({error:"Admin accounts cannot place customer orders"},403);
   data=await recoverTestPayment(db,env,claims.sub,input.sessionId,{},input.checkout,input.releaseUnusedForCod===true);
  }
  else if(path.endsWith("/refund"))data=await requestTestRefund(db,env,claims,input.sessionId);
  else if(path.endsWith("/refund-status"))data=await recoverTestRefund(db,env,claims,input.sessionId);
  else return reply({error:"Not found"},404);
  return reply({data});
 }catch(error){
  if(error instanceof CustomerBlocked)return reply({code:"CUSTOMER_BLOCKED",error:error.message},403);
  if(error.message==="Delivery option unavailable")return reply({error:"Select an available delivery or pickup option.",code:"DELIVERY_UNAVAILABLE"},409);
  if(error.message==="Online payment disabled")return reply({error:"Online payment is turned off",code:"ONLINE_DISABLED"},403);
  if(path.endsWith("/cancel") && error instanceof StatusError)return reply({error:error.message,code:"CANCELLATION_UNAVAILABLE"},409);
  const diagnostic=paymentDiagnostic(error);
  console.warn(JSON.stringify({event:"payment_operation_failed",operation:path.split("/").pop(),stage,...diagnostic,testMode:isTestPayment(env)}));
  if(diagnostic.category==="firestore_http" && diagnostic.upstreamStatus===429)
   return reply({error:"Payment database temporarily unavailable. Do not pay again; recover existing session when service returns.",code:"PAYMENT_DATABASE_LIMIT",retryAfterSeconds:60},503);
  return reply({error:"Payment operation incomplete; recover existing session before retrying",code:"PAYMENT_RECONCILIATION_REQUIRED"},409);
 }
}
