import {unpack} from "./firestore.js";

// Missing flags predate the switches. Never take payment permissions from the cart.
const enabled=value=>value===undefined||value===true||value==="true"||value===1;
export async function paymentMethods(get){
 const doc=await get("settings","shop_info") || await get("settings","store_config");
 const info=unpack(doc);
 const cod=enabled(info.codEnabled);
 return {cod,deliveryQr:cod&&enabled(info.upiEnabled),online:enabled(info.onlinePaymentEnabled)};
}
export const onlineEnabled=db=>db.transaction(async get=>({
 writes:[],result:(await paymentMethods(get)).online
}));
export const onlineDisabled=(sessionId,testMode)=>({sessionId,testMode,status:"online_disabled"});
