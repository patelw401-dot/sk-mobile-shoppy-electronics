import {compactImageUrl,orderImageUrl} from "./orderImage.js";
import {alternateContact,orderNotification} from "./orders.js";
import {fields,unpack} from "./firestore.js";
import {OfferChanged,priceOffer} from "./offerPricing.js";
import {allowedDelivery,paymentMethods,onlineDisabled} from "./paymentMethods.js";
import {isTestPayment,assertRazorpayTestConfig,createTestGatewayOrder,verifyTestGatewayPayment} from "./razorpay.js";

// Internal staging-only functions. No public checkout until fulfillment/reconciliation is implemented.
const collection="paymentSessions";
const lockCollection="paymentCustomerLocks";
const lockId=(uid,env)=>(isTestPayment(env)?"test-":"live-")+requireId(uid);
const requireId=v=>{if(typeof v!=="string"||! /^[\w-]{1,128}$/.test(v))throw new Error("Invalid identifier");return v};
const sessionId=v=>{if(typeof v!=="string"||! /^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/.test(v))throw new Error("Invalid checkout ID");return v};
const text=(v,n)=>typeof v==="string"?v.trim().slice(0,n):"";
const patch=(db,id,data)=>({update:{name:db.name(collection,id),fields:fields(data)},updateMask:{fieldPaths:Object.keys(data)},currentDocument:{exists:true}});
function owned(doc,uid,env){if(!doc||unpack(doc).customerId!==uid||unpack(doc).testMode!==isTestPayment(env))throw new Error("Payment session unavailable");return unpack(doc)}
function clientSession(s,env){return {sessionId:s.id,gatewayOrderId:s.gatewayOrderId,amountPaise:s.amountPaise,currency:"INR",clientKeyId:env.RAZORPAY_KEY_ID,status:s.status,testMode:isTestPayment(env)}}
async function quote(get,input,now,methods){
 const deliveryMethod=allowedDelivery(input.deliveryMethod,methods);
 if(!deliveryMethod)throw new Error("Delivery option unavailable");
 const customerName=text(input.customerName,120),phone=text(input.phone,30),address=text(input.address,600);
 if(!customerName||phone.replace(/\D/g,"").length<10||!address||!Array.isArray(input.items)||!input.items.length||input.items.length>50)throw new Error("Invalid checkout");
 const quantities=new Map();
 const requested=input.items.map(i=>{const id=requireId(i.id),quantity=i.quantity;
  if(!Number.isSafeInteger(quantity)||quantity<1||quantity>99)throw new Error("Invalid quantity");
  quantities.set(id,(quantities.get(id)||0)+quantity);return {id,quantity,color:text(i.color,80)};});
 const products=new Map();
 for(const [id,q] of quantities){
  const doc=await get("products",id),p=unpack(doc);
  if(!doc||p.active===false||p.isActive===false||p.inStock===false||!Number.isSafeInteger(p.stock)||p.stock<q||!Number.isSafeInteger(p.price)||p.price<1)throw new Error("Product unavailable");
  const categories=[p.categorySlug,p.category].filter(v=>typeof v==="string"&&v.trim()).map(v=>v.toLowerCase().replace(/[^a-z0-9]/g,""));
  if(!categories.length||categories.some(v=>/^(new|old|used|secondhand|refurbished|preowned)?(smartphones?|mobilephones?|mobiles?|phones?)$|^preowned$/.test(v)))throw new Error("Phone sales — Coming Soon");
  products.set(id,p);
 }
 const items=requested.map(i=>{const p=products.get(i.id);return {...i,price:p.price,subtotal:p.price*i.quantity,name:text(p.name,200)||"Product",imageUrl:orderImageUrl(p),brand:text(p.brand,100),category:text(p.categorySlug||p.category,100)}});
 const subtotal=items.reduce((s,i)=>s+i.subtotal,0);
 if(!Number.isSafeInteger(subtotal)||subtotal<1||subtotal>21474836)throw new Error("Invalid total");
 const offer=input.couponCode?priceOffer(unpack(await get("settings","offer_banners")).banners,input,items,subtotal,now):{discount:0,total:subtotal,offerCampaignId:"",couponCode:""};
 // Match current COD Worker delivery pricing (zero). Review before enabling online checkout.
 return {customerName,phone,...alternateContact(input.alternatePhone),address,pinCode:text(input.pinCode,12),city:text(input.city,100),state:text(input.state,100),deliveryMethod,notes:text(input.notes,800),items,subtotal,...offer,deliveryCharge:0};
}
function sameQuote(a,b){
 const keys=["customerName","phone","alternatePhone","address","pinCode","city","state","deliveryMethod","notes",
  "subtotal","discount","deliveryCharge","total","couponCode","offerCampaignId"];
 if(!a||keys.some(k=>a[k]!==b[k])||!Array.isArray(a.items)||a.items.length!==b.items.length)return false;
 // Product display names and image URLs can change without changing the purchase.
 const lines=q=>q.items.map(i=>JSON.stringify([i.id,i.quantity,i.color,i.price,i.subtotal])).sort();
 const previous=lines(a);
 return lines(b).every((line,index)=>line===previous[index]);
}
const closed=s=>["fulfilled","abandoned","superseded"].includes(s.status)||s.refundState==="processed";

// Called only after recovery has checked for captures and found zero payment attempts.
// The gateway lookup happens outside Firestore. Re-check ownership and state under the lock.
export async function reviewUnusedCheckout(db,env,uid,session,input,gatewayOrder,releaseForCod=false){
 const id=sessionId(session.id);
 const order=gatewayOrder;
 if(session.receipt!==id||session.currency!=="INR"||order.id!==session.gatewayOrderId||
    order.receipt!==id||order.currency!=="INR"||order.amount!==session.amountPaise)
  throw new Error("Gateway session mismatch");
 if(order.status!=="created"||order.attempts!==0||order.amount_paid!==0||order.amount_due!==session.amountPaise)
  return {sessionId:id,status:"payment_pending",testMode:isTestPayment(env)};
 return db.transaction(async get=>{
  const methods=await paymentMethods(get);
  if(releaseForCod && (methods.online || !methods.cod))throw new Error("Session changed");
  if(!releaseForCod && !methods.online)return {writes:[],result:onlineDisabled(id,isTestPayment(env))};
  const lock=unpack(await get(lockCollection,lockId(uid,env)));
  const s=owned(await get(collection,id),uid,env);
  if(lock.sessionId!==id||lock.customerId!==uid||lock.testMode!==isTestPayment(env)||
     s.id!==id||s.receipt!==id||s.status!=="ready"||s.gatewayOrderId!==order.id||
     s.amountPaise!==order.amount||s.currency!==order.currency||s.order?.total*100!==s.amountPaise||
     s.paymentId||s.capturedAt||s.refundState||await get("orders",(isTestPayment(env)?"TEST-RZP-":"RZP-")+id))
   throw new Error("Session changed");
  if(releaseForCod || !allowedDelivery(s.order.deliveryMethod,methods)){
   // Disabled fulfillment can retire only a verified, unused gateway order.
   // A customer can close an unused checkout to pay on delivery while online payments are paused.
   return {writes:[patch(db,id,{status:"superseded",updatedAt:Date.now()})],
    result:{sessionId:id,status:"superseded",testMode:isTestPayment(env)}};
  }
  if(!input)throw new Error("Session changed");
  const now=Date.now(),current=await quote(get,input,now,methods);
  if(input.expectedAmountPaise!==current.total*100)throw new Error("Checkout total changed");
  if(sameQuote(s.order,current))
   return {writes:[],result:{...clientSession(s,env),checkoutMatched:true}};
  // Retire only the app checkout. Keep the original receipt, quote and gateway ID
  // for any late verified capture. Never hand its payment options to the new cart.
  return {writes:[patch(db,id,{status:"superseded",updatedAt:now})],
   result:{sessionId:id,status:"superseded",canStartNew:true,testMode:isTestPayment(env)}};
 });
}
export async function pendingPaymentSession(db,env,uid){
 assertRazorpayTestConfig(env);requireId(uid);
 return db.transaction(async get=>{
  const lock=unpack(await get(lockCollection,lockId(uid,env)));
  if(!lock.sessionId)return {writes:[],result:{sessionId:"",status:"none",testMode:isTestPayment(env)}};
  const s=owned(await get(collection,sessionId(lock.sessionId)),uid,env);
  const terminal=closed(s);
  return {writes:[],result:{sessionId:terminal?"":s.id,status:terminal?"none":s.status,testMode:isTestPayment(env)}};
 });
}
// Only a fresh request rejected before session creation may discard its local ID.
export class NewQuoteChanged extends Error {}
export async function startPaymentSession(db,env,uid,input,gateway=createTestGatewayOrder){
 assertRazorpayTestConfig(env);requireId(uid);
 const id=sessionId(input.sessionId);
 const claimed=await db.transaction(async get=>{
  const methods=await paymentMethods(get);
  if(!methods.online)throw new Error("Online payment disabled");
  const existing=await get(collection,id);
  if(existing){
   const s=owned(existing,uid,env);
   if(s.status==="ready"){
    const current=await quote(get,input,Date.now(),methods);
    if(!sameQuote(s.order,current)||current.total*100!==s.amountPaise||
       (input.expectedAmountPaise!==undefined&&input.expectedAmountPaise!==s.amountPaise))
     throw new Error("Checkout total changed");
   }
   return {writes:[],result:{fresh:false,s}};
  }
  const lock=unpack(await get(lockCollection,lockId(uid,env)));
  if(lock.sessionId){const prior=owned(await get(collection,sessionId(lock.sessionId)),uid,env);if(!closed(prior))throw new Error("Existing payment requires reconciliation");}
  const now=Date.now();
  let order;
  try { order=await quote(get,input,now,methods); }
  catch(error){
   if(error instanceof OfferChanged)throw new NewQuoteChanged(error.message);
   throw error;
  }
  if(order.items.some((item,index)=>input.items[index].expectedPrice!==undefined&&input.items[index].expectedPrice!==item.price)||
     (input.expectedAmountPaise!==undefined&&(!Number.isSafeInteger(input.expectedAmountPaise)||input.expectedAmountPaise!==order.total*100)))
   throw new NewQuoteChanged("Checkout total changed");
  if(!isTestPayment(env) && env.ENABLE_RAZORPAY_LIVE_CHECKOUT!=="true")throw new Error("Live checkout disabled");
  if(!isTestPayment(env) && order.total>10 && (env.ENABLE_RAZORPAY_PUBLIC_CHECKOUT!=="true" || input.publicCheckoutVersion!==1))throw new Error("Checkout exceeds ₹10; update your app for public checkout");
  const s={id,customerId:uid,order,amountPaise:order.total*100,currency:"INR",receipt:id,status:"creating",testMode:isTestPayment(env),createdAt:now,updatedAt:now};
  return {writes:[{update:{name:db.name(collection,id),fields:fields(s)},currentDocument:{exists:false}},{update:{name:db.name(lockCollection,lockId(uid,env)),fields:fields({sessionId:id,customerId:uid,testMode:isTestPayment(env),updatedAt:now})}}],result:{fresh:true,s}};
 });
 if(!claimed.fresh){
  if(claimed.s.status==="ready"||claimed.s.status==="captured_pending_fulfillment")return clientSession(claimed.s,env);
  throw new Error("Payment session requires reconciliation; do not retry gateway creation");
 }
 // External call is OUTSIDE the transaction. A timeout/crash leaves a durable creating lock.
 // Do not automatically recreate gateway orders after an ambiguous response.
 const order=await gateway(env,claimed.s.amountPaise,claimed.s.receipt);
 if(order.amountPaise!==claimed.s.amountPaise||order.currency!=="INR"||!/^order_[A-Za-z0-9]+$/.test(order.gatewayOrderId||""))throw new Error("Unexpected gateway session");
 return db.transaction(async get=>{
  const s=owned(await get(collection,id),uid,env);
  if(s.status!=="creating")throw new Error("Payment session state changed");
  const changes={gatewayOrderId:order.gatewayOrderId,status:"ready",updatedAt:Date.now()};
  // If the store paused payments while the gateway was responding, retain the
  // receipt for reconciliation but withhold the SDK credentials.
  const methods=await paymentMethods(get);
  if(!allowedDelivery(s.order.deliveryMethod,methods)){
   // Retain the receipt for reconciliation without exposing payment credentials.
   changes.status="superseded";
   return {writes:[patch(db,id,changes)],result:{sessionId:id,status:"superseded",testMode:isTestPayment(env)}};
  }
  const enabled=methods.online;
  return {writes:[patch(db,id,changes)],result:enabled?clientSession({...s,...changes},env):onlineDisabled(id,isTestPayment(env))};
 });
}
export async function recordCapturedPayment(db,env,uid,input,verify=verifyTestGatewayPayment){
 assertRazorpayTestConfig(env);requireId(uid);
 const id=sessionId(input.sessionId);
 const s=await db.transaction(async get=>({writes:[],result:owned(await get(collection,id),uid,env)}));
 if(["captured_pending_fulfillment","fulfilled"].includes(s.status)){
  if(s.paymentId!==input.paymentId)throw new Error("Payment already recorded");
  return {sessionId:id,status:s.status,testMode:isTestPayment(env)};
 }
 if(!["ready","superseded"].includes(s.status))throw new Error("Payment session not ready");
 const confirmed=await verify(env,s,input.paymentId,input.signature);
 if(confirmed.status!=="captured"||confirmed.gatewayOrderId!==s.gatewayOrderId||confirmed.amountPaise!==s.amountPaise||confirmed.currency!=="INR"||confirmed.paymentId!==input.paymentId||!/^pay_[A-Za-z0-9]+$/.test(confirmed.paymentId))throw new Error("Unexpected verified payment");
 return db.transaction(async get=>{
  const current=owned(await get(collection,id),uid,env);
  const payment=await get("paymentReceipts",confirmed.paymentId);
  if(["captured_pending_fulfillment","fulfilled"].includes(current.status)&&current.paymentId===confirmed.paymentId&&payment&&unpack(payment).sessionId===id)return {writes:[],result:{sessionId:id,status:current.status,testMode:isTestPayment(env)}};
  if(!["ready","superseded"].includes(current.status)||current.gatewayOrderId!==confirmed.gatewayOrderId||current.amountPaise!==confirmed.amountPaise||payment)throw new Error("Payment state conflict");
  const now=Date.now(),status="captured_pending_fulfillment";
  return {writes:[patch(db,id,{status,paymentId:confirmed.paymentId,capturedAt:now,updatedAt:now}),{update:{name:db.name("paymentReceipts",confirmed.paymentId),fields:fields({sessionId:id,customerId:uid,gatewayOrderId:current.gatewayOrderId,amountPaise:current.amountPaise,currency:"INR",testMode:isTestPayment(env),capturedAt:now})},currentDocument:{exists:false}}],result:{sessionId:id,status,testMode:isTestPayment(env)}};
 });
}

// A captured receipt is necessary but not sufficient for order fulfillment.
// All inventory, order, receipt and session writes commit together or none do.
// Never call the gateway inside the Firestore transaction.
export async function fulfillCapturedTestOrder(db,env,uid,input){
 assertRazorpayTestConfig(env);requireId(uid);
 const id=sessionId(input.sessionId);
 return db.transaction(async get=>{
  const s=owned(await get(collection,id),uid,env);
  const orderId=(isTestPayment(env)?"TEST-RZP-":"RZP-")+id;
  const existing=await get("orders",orderId);
  if(s.status==="fulfilled"){
   const prior=unpack(existing);
   if(!existing||prior.customerId!==uid||prior.paymentGatewayRef!==s.paymentId||prior.paymentSessionId!==id||prior.testMode!==isTestPayment(env))throw new Error("Fulfillment record conflict");
   return {writes:[],result:{sessionId:id,orderId,status:"fulfilled",testMode:isTestPayment(env)}};
  }
  if(s.status!=="captured_pending_fulfillment")throw new Error("Verified captured payment required");
  if(s.refundState) return {writes:[],result:{sessionId:id,status:"refund_"+s.refundState,testMode:isTestPayment(env)}};
  if(!/^pay_[A-Za-z0-9]+$/.test(s.paymentId||""))throw new Error("Invalid stored payment");
  const receiptDoc=await get("paymentReceipts",s.paymentId),receipt=unpack(receiptDoc);
  if(!receiptDoc||receipt.sessionId!==id||receipt.customerId!==uid||receipt.gatewayOrderId!==s.gatewayOrderId||receipt.amountPaise!==s.amountPaise||receipt.currency!=="INR"||receipt.testMode!==isTestPayment(env)||receipt.fulfilledOrderId)throw new Error("Payment receipt conflict");
  const now=Date.now();
  const blocked=reason=>({writes:[patch(db,id,{fulfillmentIssue:reason,updatedAt:now})],result:{sessionId:id,status:"captured_pending_fulfillment",reason,testMode:isTestPayment(env)}});
  if(existing)return blocked("order_id_conflict");
  const q=s.order;
  if(!q||!Number.isSafeInteger(q.total)||q.total<1||q.total*100!==s.amountPaise||!Array.isArray(q.items)||!q.items.length||q.items.length>50)throw new Error("Invalid stored quote");
  const quantities=new Map();
  let subtotal=0;
  for(const i of q.items){
   const key=requireId(i.id);
   if(!Number.isSafeInteger(i.quantity)||i.quantity<1||i.quantity>99||!Number.isSafeInteger(i.price)||i.price<1||i.subtotal!==i.price*i.quantity)throw new Error("Invalid stored item");
   subtotal+=i.subtotal;quantities.set(key,(quantities.get(key)||0)+i.quantity);
  }
  if(!Number.isSafeInteger(subtotal)||subtotal!==q.subtotal||!Number.isSafeInteger(q.discount)||q.discount<0||q.deliveryCharge!==0||subtotal-q.discount!==q.total)throw new Error("Stored quote amount conflict");
  const writes=[],productImages=new Map();
  for(const [key,quantity] of quantities){
   const doc=await get("products",key),p=unpack(doc);
   if(!doc||p.active===false||p.isActive===false||p.inStock===false||!Number.isSafeInteger(p.stock)||p.stock<quantity)return blocked("stock_unavailable");
   const cats=[p.categorySlug,p.category].filter(v=>typeof v==="string"&&v.trim()).map(v=>v.toLowerCase().replace(/[^a-z0-9]/g,""));
   if(!cats.length||cats.some(v=>/^(new|old|used|secondhand|refurbished|preowned)?(smartphones?|mobilephones?|mobiles?|phones?)$|^preowned$/.test(v)))return blocked("product_unavailable");
   productImages.set(key,orderImageUrl(p));
   writes.push({update:{name:db.name("products",key),fields:fields({stock:p.stock-quantity,inStock:p.stock>quantity})},updateMask:{fieldPaths:["stock","inStock"]},currentDocument:{exists:true}});
  }
  const items=q.items.map(i=>({...i,imageUrl:compactImageUrl(i.imageUrl)||productImages.get(i.id)||""}));
  const order={...q,items,id:orderId,orderId,customerId:uid,pincode:q.pinCode,deliveryType:q.deliveryMethod,paymentMethod:isTestPayment(env)?"Razorpay Online (TEST)":"Razorpay Online",paymentStatus:"Paid",transactionStatus:"Captured",bankSettlementStatus:isTestPayment(env)?"Test — no real settlement":"Pending verification",paymentGatewayRef:s.paymentId,gatewayOrderId:s.gatewayOrderId,paymentSessionId:id,paidAmountPaise:s.amountPaise,paymentCollectedAt:s.capturedAt,paymentCollectedBy:"Razorpay",testMode:isTestPayment(env),idempotencyKey:id,orderStatus:"Order Placed",status:"Order Placed",orderDate:new Intl.DateTimeFormat("en-IN",{dateStyle:"medium",timeZone:"Asia/Kolkata"}).format(now),stockTracking:true,stockDeducted:true,createdAt:now,updatedAt:now,statusHistory:[{status:"Order Placed",timestamp:now,note:"Verified Razorpay capture",updatedBy:"Server"}]};
  writes.push({update:{name:db.name("orders",orderId),fields:fields(order)},currentDocument:{exists:false}});
  writes.push(orderNotification(db,uid,orderId,"Order Placed",now,order));
  writes.push({update:{name:db.name("paymentReceipts",s.paymentId),fields:fields({fulfilledOrderId:orderId,fulfilledAt:now})},updateMask:{fieldPaths:["fulfilledOrderId","fulfilledAt"]},currentDocument:{exists:true}});
  writes.push(patch(db,id,{status:"fulfilled",orderId,fulfillmentIssue:"",fulfilledAt:now,updatedAt:now}));
  return {writes,result:{sessionId:id,orderId,status:"fulfilled",testMode:isTestPayment(env)}};
 });
}
