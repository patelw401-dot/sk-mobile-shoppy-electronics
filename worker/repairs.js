import {fields,unpack} from "./firestore.js";
const text=(v,n)=>typeof v==="string"?v.trim().slice(0,n):"";
export async function createRepair(db,uid,input){
 if(!/^[\w.-]{1,128}$/.test(uid)||uid==="."||uid==="..")throw new Error("Invalid customer");
 const bookingId=input.bookingId;
 if(typeof bookingId!=="string"||!/^SKM-REP-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(bookingId))throw new Error("Invalid booking ID");
 const customerName=text(input.customerName,120),phone=text(input.phone,30),brand=text(input.brand,100),model=text(input.model,100),problem=text(input.problem,1000),address=text(input.address,600),pickupRequired=input.pickupRequired===true;
 if(!customerName||phone.replace(/\D/g,"").length<10||!brand||!model||!problem||(pickupRequired&&!address))throw new Error("Invalid repair details");
 return db.transaction(async get=>{
  const existing=await get("repairBookings",bookingId);
  if(existing){const booking=unpack(existing);if(booking.customerId!==uid)throw new Error("Booking unavailable");return {writes:[],result:booking};}
  const now=Date.now();
  const booking={id:bookingId,customerId:uid,customerName,phone,brand,model,problem,address,pickupRequired,preferredDate:text(input.preferredDate,100),notes:text(input.notes,1000),estimatedCost:"",repairStatus:"Requested",createdAt:now};
  const notificationId="SERVER_REP_"+bookingId+"_REQUESTED";
  const notification={id:notificationId,customerId:uid,title:"Repair Requested",message:"Your repair booking ("+bookingId+") has been received.",type:"REPAIR",referenceId:bookingId,status:"Requested",timestamp:now,isRead:false};
  return {writes:[{update:{name:db.name("repairBookings",bookingId),fields:fields(booking)},currentDocument:{exists:false}},{update:{name:db.name("customers/"+uid+"/notifications",notificationId),fields:fields(notification)}}],result:booking};
 });
}
