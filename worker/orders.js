import {orderImageUrl} from "./orderImage.js";
import {fields,unpack,encode} from "./firestore.js";
import {priceOffer} from "./offerPricing.js";
import {paymentMethods,allowedDelivery} from "./paymentMethods.js";
const id=v=>{if(typeof v!=="string"||! /^[\w.-]{1,128}$/.test(v)||v==="."||v==="..")throw new Error("Invalid identifier");return v};
export function alternateContact(value){
 const alternatePhone=typeof value==="string"?value.trim():"";
 if(!alternatePhone)return {};
 if(!/^[0-9]{10}$/.test(alternatePhone))throw new Error("Invalid alternate phone");
 return {alternatePhone};
}
const text=(v,n)=>typeof v==="string"?v.trim().slice(0,n):"";
const patch=(name,data)=>({update:{name,fields:fields(data)},updateMask:{fieldPaths:Object.keys(data)},currentDocument:{exists:true}});
// Separate trusted IDs avoid collisions with legacy client-generated notifications.
export const orderNotification=(db,uid,orderId,status,now,order)=>{
 const items=Array.isArray(order?.items)?order.items:[];
 const names=items.slice(0,3).map(i=>text(i.name,100)||"Product").join(", ");
 const quantity=items.reduce((sum,i)=>sum+(Number.isSafeInteger(i.quantity)&&i.quantity>0?i.quantity:0),0);
 const amount=Number.isSafeInteger(order?.total)? " · ₹"+order.total.toLocaleString("en-IN"):"";
 const details=names?names+(items.length>3?" +"+(items.length-3)+" more":"")+" · "+quantity+" item(s)"+amount+"\n":"";
 const notificationId="SERVER_ORD_"+orderId+"_"+status.toUpperCase().replace(/ /g,"_");
 const data={id:notificationId,customerId:uid,title:status==="Order Placed"?status:"Order Update: "+status,message:details+"Your order ("+orderId+") status: "+status+".",type:"ORDER",referenceId:orderId,status,timestamp:now,isRead:false};
 return {update:{name:db.name("customers/"+id(uid)+"/notifications",notificationId),fields:fields(data)}};
};
// This server-owned collection is separate from editable customer profiles.
// A missing record means the customer's first COD order is allowed by default.
async function customerCodAllowed(get, uid) {
 return !(await get("codRestrictions", id(uid)));
}
export function codStatus(db, uid) {
 return db.transaction(async get => ({
  writes: [], result: { allowed: await customerCodAllowed(get, uid) }
 }));
}
function payOnDelivery(order) {
 return ["Cash on Delivery","Cash on Delivery (COD)","COD","UPI / QR Code on Delivery"].includes(order.paymentMethod)
  && (!order.paymentGatewayRef || String(order.paymentGatewayRef).startsWith("COD-"));
}
// The catalogue determines the charge. The client only confirms what it saw, in INR.
export class CheckoutChanged extends Error {
 constructor(){super("Prices or offers changed. No order was placed. Review the updated total and confirm again.")}
}

function checkDeliveryPrices(input, items, payable) {
 // Older coupon checkouts already send a confirmed, discounted total.
 const expected = input.total === undefined && text(input.couponCode,40) ? input.offerExpectedTotal : input.total;
 if (!Number.isSafeInteger(expected) || expected < 1)
  throw new StatusError("Update the app and review the checkout total before ordering.");
 if (expected !== payable || items.some((item, index) => {
  const shown = input.items[index].expectedPrice;
  return shown !== undefined && shown !== item.price;
 })) throw new CheckoutChanged();
}

export async function createOrder(db,uid,input){
 const orderId=id(input.orderId), customerName=text(input.customerName,120),phone=text(input.phone,30),address=text(input.address,600);
 if(!customerName||phone.replace(/\D/g,"").length<10||!address||!Array.isArray(input.items)||!input.items.length||input.items.length>50)throw new Error("Invalid order");
 const quantities=new Map();
 const requested=input.items.map(i=>{const key=id(i.id),q=i.quantity;if(!Number.isSafeInteger(q)||q<1||q>99)throw new Error("Invalid quantity");quantities.set(key,(quantities.get(key)||0)+q);return {id:key,quantity:q,color:text(i.color,80)}});
 return db.transaction(async get=>{
  const existing=await get("orders",orderId);
  if(existing){const o=unpack(existing);if(o.customerId!==uid)throw new Error("Order unavailable");return {writes:[],result:o}}
  const methods=await paymentMethods(get);
  const deliveryMethod=allowedDelivery(input.deliveryMethod,methods);
  if(!deliveryMethod)throw new StatusError("Select an available delivery or pickup option.");
  if(!methods.cod||(input.paymentMethod==="UPI / QR Code on Delivery"&&!methods.deliveryQr))
   throw new StatusError("This delivery payment method is turned off. Review the available options.");
  if(!await customerCodAllowed(get,uid))
   throw new StatusError("Payment on delivery is unavailable after a cancellation. Please pay online.");
  const products=new Map(),writes=[];
  for(const [key,q] of quantities){
   const doc=await get("products",key),p=unpack(doc);
   if(!doc||p.active===false||p.isActive===false||p.inStock===false||!Number.isSafeInteger(p.stock)||p.stock<q||!Number.isSafeInteger(p.price)||p.price<1)throw new Error("Product unavailable");
   const categories=[p.categorySlug,p.category].filter(v=>typeof v==="string"&&v.trim()).map(v=>v.toLowerCase().replace(/[^a-z0-9]/g,""));
   if(!categories.length||categories.some(v=>/^(new|old|used|secondhand|refurbished|preowned)?(smartphones?|mobilephones?|mobiles?|phones?)$|^preowned$/.test(v)))throw new Error("Phone sales — Coming Soon");
   products.set(key,p);
  }
  const items=requested.map(i=>{const p=products.get(i.id);return {...i,price:p.price,subtotal:p.price*i.quantity,name:p.name||"Product",imageUrl:orderImageUrl(p),brand:p.brand||"",category:p.category||""}});
  const total=items.reduce((s,i)=>s+i.subtotal,0);if(!Number.isSafeInteger(total)||total>2147483647)throw new Error("Invalid total");
  const now=Date.now(),pinCode=text(input.pinCode,12);
  let offer={discount:0,total,offerCampaignId:"",couponCode:""};
  if(input.couponCode){
   const banners=unpack(await get("settings","offer_banners")).banners;
   try { offer=priceOffer(banners,input,items,total,now); }
   catch { throw new CheckoutChanged(); }
  }
  checkDeliveryPrices(input,items,offer.total);
  for(const [key,q] of quantities){
   const stock=products.get(key).stock;
   writes.push(patch(db.name("products",key),{stock:stock-q,inStock:stock>q}));
  }
  const order={id:orderId,orderId,customerId:uid,customerName,phone,...alternateContact(input.alternatePhone),address,pinCode,pincode:pinCode,city:text(input.city,100),state:text(input.state,100),deliveryMethod,deliveryType:deliveryMethod,notes:text(input.notes,800),paymentMethod:input.paymentMethod==="UPI / QR Code on Delivery"?input.paymentMethod:"Cash on Delivery",paymentStatus:"Pending",idempotencyKey:orderId,orderStatus:"Order Placed",status:"Order Placed",orderDate:new Intl.DateTimeFormat("en-IN",{dateStyle:"medium",timeZone:"Asia/Kolkata"}).format(now),items,subtotal:total,...offer,deliveryCharge:0,stockTracking:true,stockDeducted:true,createdAt:now,updatedAt:now,statusHistory:[{status:"Order Placed",timestamp:now,note:"Order placed",updatedBy:"Customer"}]};
  writes.push({update:{name:db.name("orders",orderId),fields:fields(order)},currentDocument:{exists:false}});
  writes.push(orderNotification(db,uid,orderId,"Order Placed",now,order));
  return {writes,result:order};
 });
}
export async function cancelOrder(db,uid,input,claims={}){
 const key=id(input.orderId),reason=text(input.reason,500);
 return db.transaction(async get=>{
  const doc=await get("orders",key),o=unpack(doc);
  if(!doc)throw new Error("Order unavailable");
  let admin=false;
  if(o.customerId!==uid){
   admin=isStoreOwner(claims);
   if(!admin)throw new Error("Order unavailable");
  }
  const status=o.orderStatus||o.status;
  if(status==="Cancelled")return {writes:[],result:{cancelled:true}};
  if(status==="Delivered")throw new Error("Delivered order");
  const online=(o.paymentGatewayRef && !String(o.paymentGatewayRef).startsWith("COD-")) ||
   /razorpay/i.test(o.paymentMethod) || /^(?:TEST-)?RZP-/.test(key);
  if(online && /ship|out for delivery/i.test(status))
   throw new StatusError("Online order already shipped; contact the store for a return.");
  const writes=[],quantities=new Map(),unrestoredItems=[];
  if(o.stockDeducted===true){
   for(const i of o.items){const k=id(i.id);if(!Number.isSafeInteger(i.quantity)||i.quantity<1)throw new Error("Invalid stored quantity");quantities.set(k,(quantities.get(k)||0)+i.quantity)}
   for(const [k,q] of quantities){
    const p=await get("products",k);
    if(!p){unrestoredItems.push({id:k,quantity:q});continue;}
    const {stock,archived,active,isActive}=unpack(p);
    if(!Number.isSafeInteger(stock)||stock<0||!Number.isSafeInteger(stock+q))throw new Error("Invalid stock");
    writes.push(patch(db.name("products",k),{stock:stock+q,inStock:archived!==true&&active!==false&&isActive!==false}));
   }
  }
  const now = Date.now();
  const update = patch(db.name("orders", key), {orderStatus:"Cancelled",status:"Cancelled",cancellationReason:reason,updatedAt:now,stockDeducted:false,...(unrestoredItems.length?{unrestoredItems}:{}),...(online&&o.paymentGatewayRef&&o.paymentStatus==="Paid"?{paymentStatus:"Refund Required"}:{})});
  appendHistory(update, doc, {status:"Cancelled",timestamp:now,note:reason,updatedBy:admin?"Admin":"Customer"});
  writes.push(update);
  // Commit the restriction with cancellation and stock restoration, never on a retry.
  if(!admin && !isStoreOwner(claims) && payOnDelivery(o)){
   writes.push({update:{name:db.name("codRestrictions",id(uid)),fields:fields({orderId:key,blockedAt:now})}});
  }
  writes.push(orderNotification(db,o.customerId,key,"Cancelled",now,o));
  return {writes,result:{cancelled:true}};
 });
}


export function isStoreOwner(claims) {
 return claims?.email_verified === true && claims.email === "skmobileshoppyandelectronics@gmail.com";
}

export class StatusError extends Error {}

const stages = [
 ["Pending", "Order Placed"],
 ["Confirmed", "Order Confirmed"],
 ["Processing", "Preparing / Packed"],
 ["Shipped", "Shipped / Out for Delivery"],
 ["Delivered"]
];

export async function updateOrderStatus(db, uid, input, claims) {
 if (!isStoreOwner(claims)) throw new StatusError("Verified store owner required.");
 const orderId = id(input.orderId);
 const target = stages.findIndex(group => group[0] === input.status);
 if (target < 1) throw new StatusError("Unsupported order status.");
 return db.transaction(async get => {
  const doc = await get("orders", orderId);
  if (!doc) throw new StatusError("Order does not exist.");
  const order = unpack(doc);
  const current = stages.findIndex(group => group.includes(order.orderStatus || order.status));
  if (current < 0 || (target !== current && target !== current + 1))
   throw new StatusError("Invalid status transition. Refresh orders and select the next stage.");
  const result = { orderId, status: input.status, orderStatus: input.status };
  if (order.status === input.status && order.orderStatus === input.status) return { writes: [], result };
  const now = Date.now();
  const write = patch(db.name("orders", orderId), {
   status: input.status, orderStatus: input.status, updatedAt: now, lastUpdatedBy: claims.email
  });
  appendHistory(write, doc, {status: input.status, timestamp: now, updatedBy: "Admin", note: text(input.note, 500) || "Status updated"});
  return { writes: [write, orderNotification(db,order.customerId,orderId,input.status,now,order)], result };
 });
}

function appendHistory(write, doc, entry) {
 const history = doc.fields.statusHistory?.arrayValue?.values || [];
 write.update.fields.statusHistory = {arrayValue: {values: [...history, encode(entry)]}};
 write.updateMask.fieldPaths.push("statusHistory");
}
