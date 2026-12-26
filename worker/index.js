import {CustomerBlocked} from "./customerBlocks.js";
import {paymentPaths,paymentRoute} from "./paymentRoutes.js";
import {verifyFirebaseToken} from "./auth.js";
import {createRepair,updateRepairStatus} from "./repairs.js";
import {firestore} from "./firestore.js";
import {rewardIntegrationRoute} from "./rewardIntegrationRoute.js";
import {createOrder,cancelOrder,codStatus,isStoreOwner,updateOrderStatus,StatusError,CheckoutChanged} from "./orders.js";
const checkoutRoutes=["/orders","/orders/offer","/orders/cancel","/orders/cod-status"];
const orderRoutes=[...checkoutRoutes,"/orders/status","/repairs","/repairs/status"];
export default {
 async fetch(request,env,ctx) {
  const url=new URL(request.url);
  const headers={"Content-Type":"application/json","Cache-Control":"no-store","X-Content-Type-Options":"nosniff"};
  const origin=request.headers.get("Origin");
  const production=env.BACKEND_ENV==="production";
  const productionConfig=production && env.FIREBASE_PROJECT_ID==="gen-lang-client-0232823199" && env.FIRESTORE_DATABASE==="ai-studio-android-skmobile-a123a057-9048-4d09-88d8-cfb38e18df87";
  const browserPayment=paymentPaths.includes(url.pathname)&&/\/payments\/(live|test)\/(availability|start|verify|recover|pending|refund|refund-status|cancel)$/.test(url.pathname);
  // Production remains closed to browser traffic until the exact reviewed HTTPS origin is configured.
  let liveOrigin;
  try {const parsed=new URL(env.PRODUCTION_PAYMENT_WEB_ORIGIN||'');if(parsed.protocol==='https:'&&parsed.origin===env.PRODUCTION_PAYMENT_WEB_ORIGIN)liveOrigin=parsed.origin;}catch{}
  const browserOrder=productionConfig&&env.ENABLE_PRODUCTION_ORDERS==="true"&&
    checkoutRoutes.includes(url.pathname);
  const allowed=production?(browserPayment||browserOrder?liveOrigin:undefined):env.STAGING_WEB_ORIGIN;
  if(origin && origin!==allowed)return new Response(null,{status:403});
  if(origin){headers["Access-Control-Allow-Origin"]=origin;headers["Vary"]="Origin";}
  if(request.method==="OPTIONS"){
   if(!origin || !(browserPayment || orderRoutes.includes(url.pathname) || url.pathname==="/auth-check"))return new Response(null,{status:403});
   return new Response(null,{status:204,headers:{...headers,"Access-Control-Allow-Methods":"GET, POST, OPTIONS","Access-Control-Allow-Headers":"Authorization, Content-Type","Access-Control-Max-Age":"600"}});
  }
  const reply=(data,status=200)=>new Response(JSON.stringify(data),{status,headers});
  if(url.pathname==="/rewards/free-entry/claim")return rewardIntegrationRoute(request,env,reply);
  if(paymentPaths.includes(url.pathname))return paymentRoute(request,env,reply,{firestore:e=>firestore(e,task=>ctx?.waitUntil(task))});
  if(request.method==="GET" && url.pathname==="/health")return reply({status:"development",ready:false});
  if(request.method==="GET" && url.pathname==="/firebase-check"){
   const secret=production?env.PRODUCTION_DIAGNOSTIC_TOKEN:env.STAGING_DIAGNOSTIC_TOKEN;
   if(!secret || secret.length<32 || request.headers.get("Authorization")!=="Bearer "+secret)return reply({error:"Unauthorized"},401);
   if(production?!productionConfig:(env.FIREBASE_PROJECT_ID!=="sk-mobile-staging" || env.STAGING_FIREBASE_PROJECT_ID!==env.FIREBASE_PROJECT_ID || env.FIRESTORE_DATABASE!=="(default)"))return reply({error:"Staging configuration required"},503);
   try {
    const db=await firestore(env);
    await db.checkReadable();
    return reply({firebaseConnected:true,firestoreReadable:true});
   }catch(error){
    const stages={"Server credentials unavailable":"service_account_bindings","Invalid service account key format":"private_key_format","Server authentication unavailable":"google_oauth","Unexpected Firestore read response":"firestore_response"};
    const status=/^Firestore request failed: (\d{3})$/.exec(error.message);
    return reply({firebaseConnected:false,stage:status?"firestore_read":stages[error.message]||"connection",...(status?{upstreamStatus:Number(status[1])}:{})},503);
   }
  }
  const orderRoute=request.method==="POST" && orderRoutes.includes(url.pathname);
  if(orderRoute && (production?env.ENABLE_PRODUCTION_ORDERS:env.ENABLE_STAGING_ORDERS)!=="true")return reply({error:"Backend not enabled"},503);
  if(orderRoute || (request.method==="GET" && url.pathname==="/auth-check")){
   let claims;
   try {claims=await verifyFirebaseToken(request,env);}catch{return reply({error:"Authentication failed"},401);}
   if(!orderRoute)return reply({authenticated:true});
   if(isStoreOwner(claims) && ["/orders","/orders/offer"].includes(url.pathname))return reply({error:"Admin accounts cannot place customer orders"},403);
   if(production?!productionConfig:(!env.STAGING_FIREBASE_PROJECT_ID || env.FIREBASE_PROJECT_ID!==env.STAGING_FIREBASE_PROJECT_ID || env.FIREBASE_PROJECT_ID==="gen-lang-client-0232823199"))return reply({error:"Staging configuration required"},503);
   const statusRoute=["/orders/status","/repairs/status"].includes(url.pathname);
   if(statusRoute && !production && (env.FIREBASE_PROJECT_ID!=="sk-mobile-staging" || env.FIRESTORE_DATABASE!=="(default)"))return reply({error:"Staging configuration required"},503);
   if(statusRoute && !isStoreOwner(claims))return reply({error:"Verified store owner required."},403);
   try {
    const raw=await request.text();
    if(raw.length>65536)return reply({error:"Request too large"},413);
    const input=JSON.parse(raw);
    const db=await firestore(env, task => ctx?.waitUntil(task));
    if(url.pathname==="/orders/cod-status")return reply({data:await codStatus(db,claims.sub)});
    if(url.pathname==="/orders/offer" && !input.couponCode)return reply({error:"Coupon required"},400);
    const operation=url.pathname==="/repairs/status"?updateRepairStatus:url.pathname==="/repairs"?createRepair:statusRoute?updateOrderStatus:(["/orders","/orders/offer"].includes(url.pathname)?createOrder:cancelOrder);
    const result=await operation(db,claims.sub,input,claims);
    return reply({data:result});
   }catch(error){
  if(error instanceof CustomerBlocked)return reply({code:"CUSTOMER_BLOCKED",error:error.message},403);
    if(error instanceof CheckoutChanged)return reply({code:"CHECKOUT_CHANGED",error:error.message},409);
    if(orderRoute && error instanceof StatusError)return reply({error:error.message},400);
    if(statusRoute){
     if(error instanceof StatusError || error.message==="Invalid identifier")return reply({error:error.message},400);
     if(error instanceof SyntaxError)return reply({error:"Invalid request body."},400);
     return reply({error:"Could not commit the status update. Refresh orders and retry."},503);
    }
    return reply({error:"Order operation failed"},400);
   }
  }
  return reply({error:"Backend not enabled"},503);
 }
};
