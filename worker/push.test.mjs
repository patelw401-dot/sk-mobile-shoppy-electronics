import test from "node:test";
import assert from "node:assert/strict";
import {committedPushEvents,deliverPush} from "./push.js";
import {fields} from "./firestore.js";
const root="projects/test/databases/(default)";
const event={customerId:"alice",notificationId:"SERVER_ORD_o_CONFIRMED",type:"ORDER"};
const write=(data=event,path="alice/notifications/"+event.notificationId)=>({update:{name:root+"/documents/customers/"+path,fields:fields({...data,id:data.notificationId})}});
test("only matching trusted order and repair records become push events",()=>{
 assert.deepEqual(committedPushEvents([write(),write({...event,customerId:"bob"}),write(event,"alice/notifications/legacy"),write({...event,type:"OTHER"}),{delete:"anything"}],root),[event]);
});
test("push remains disabled by default",async()=>{
 await deliverPush({},[event],()=>assert.fail("unexpected read"),()=>assert.fail("unexpected send"),()=>assert.fail("unexpected credential request"));
});
test("push targets one registered account and contains no private order details",async()=>{
 const env={ENABLE_BACKGROUND_PUSH:"true",FIREBASE_PROJECT_ID:"test"};
 let calls=0;
 await deliverPush(env,[event],async uid=>{assert.equal(uid,"alice");return {fields:fields({pushToken:"test-device",phone:"private"})};},async(url,options)=>{
 calls++;assert.equal(url,"https://fcm.googleapis.com/v1/projects/test/messages:send");
 const {message}=JSON.parse(options.body);assert.equal(message.token,"test-device");assert.deepEqual(message.data,event);assert.equal(message.notification,undefined);return {ok:true};
 },async(e,scope)=>{assert.equal(scope,"https://www.googleapis.com/auth/firebase.messaging");return "test-access";});
 assert.equal(calls,1);
});
test("missing device token does not send push",async()=>{
 await deliverPush({ENABLE_BACKGROUND_PUSH:"true"},[event],async()=>null,()=>assert.fail("unexpected send"),async()=>"test-access");
});
