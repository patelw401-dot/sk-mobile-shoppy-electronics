import {unpack} from "./firestore.js";

// Missing flags predate the switches. Never take payment permissions from the cart.
const enabled=value=>value===undefined||value===true||value==="true"||value===1;
export async function paymentMethods(get){
 const doc=await get("settings","shop_info") || await get("settings","store_config");
 const info=unpack(doc);
 const cod=enabled(info.codEnabled);
 return {homeDelivery:enabled(info.homeDeliveryAvailable),pickup:enabled(info.pickupAvailable),
  cod,deliveryQr:cod&&enabled(info.upiEnabled),online:enabled(info.onlinePaymentEnabled)};
}
export const onlineEnabled=db=>db.transaction(async get=>({
 writes:[],result:(await paymentMethods(get)).online
}));
export const onlineDisabled=(sessionId,testMode)=>({sessionId,testMode,status:"online_disabled"});

// Older clients omitted the method for standard delivery. Never infer pickup.
export function allowedDelivery(value, methods) {
  if (value === undefined || value === '') value = 'Standard Free Delivery in Udgir';
  if (typeof value !== 'string') return null;
  const label = value.trim();
  if (['Standard Free Delivery in Udgir', 'Express 2-Hour Delivery in Udgir', 'Standard Delivery', 'Home Delivery'].includes(label))
    return methods.homeDelivery ? label : null;
  if (/^(?:Pickup|Store Pickup(?: at [^\r\n]+)?)$/.test(label))
    return methods.pickup ? label.slice(0, 140) : null;
  return null;
}
