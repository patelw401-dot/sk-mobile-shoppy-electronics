import {googleAccessToken} from "./auth.js";
import {unpack} from "./firestore.js";

// Only trusted transaction-generated notifications qualify. No customer PII
// or order details are sent to the lock screen or an old device.
export function committedPushEvents(writes, root) {
 const prefix=root+"/documents/customers/";
 return writes.flatMap(write=>{
  const doc=write.update;
  if(!doc?.name?.startsWith(prefix))return [];
  const parts=doc.name.slice(prefix.length).split("/");
  if(parts.length!==3||parts[1]!=="notifications"||!parts[2].startsWith("SERVER_"))return [];
  const data=unpack(doc);
  if(data.customerId!==parts[0]||data.id!==parts[2]||!["ORDER","REPAIR"].includes(data.type))return [];
  return [{customerId:parts[0],notificationId:parts[2],type:data.type}];
 });
}

export async function deliverPush(env, events, readCustomer, send=fetch, accessToken=googleAccessToken) {
 if(env.ENABLE_BACKGROUND_PUSH!=="true"||!events.length)return;
 const bearer=await accessToken(env,"https://www.googleapis.com/auth/firebase.messaging");
 for(const event of events){
  try{
   const customer=unpack(await readCustomer(event.customerId));
   const token=customer.pushToken;
   if(typeof token!=="string"||!token.trim()||token.length>4096)continue;
   const response=await send("https://fcm.googleapis.com/v1/projects/"+encodeURIComponent(env.FIREBASE_PROJECT_ID)+"/messages:send",{
    method:"POST",headers:{Authorization:"Bearer "+bearer,"Content-Type":"application/json"},
    body:JSON.stringify({message:{token,data:event,android:{priority:"HIGH",ttl:"3600s"}}})
   });
   if(!response.ok)console.warn("Background push rejected",response.status);
  }catch{console.warn("Background push delivery failed");}
 }
}
