const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const firebase = require("firebase/compat/app");
require("firebase/compat/firestore");
const { initializeTestEnvironment, assertFails, assertSucceeds } = require("@firebase/rules-unit-testing");

test("staging Orders Management and customer history permissions", async t => {
  const [host, port] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
  const config = require("./firebase.staging.json").firestore[0];
  assert.equal(config.database, "(default)");
  const env = await initializeTestEnvironment({
    projectId: "demo-order-management",
    firestore: { host, port: Number(port), rules: fs.readFileSync(config.rules, "utf8") },
  });
  t.after(() => env.cleanup());
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async ctx => {
    const db = ctx.firestore();
    await db.doc("orders/example").set({ customerId: "customer" });
    await db.doc("admins/store-admin").set({ active: true, role: "admin" });
    await db.doc("admins/disabled").set({ active: false, isAdmin: true });
    await db.doc("admins/admin@example.org").set({ active: true, role: "superadmin" });
  });
  const orders = (uid, claims = {}) => env.authenticatedContext(uid, {
    email_verified: true, ...claims,
  }).firestore().collection("orders");
  const email = 'skmobileshoppyandelectronics@gmail.com';
  const admin = orders("owner", { email });
  assert.equal((await assertSucceeds(admin.get())).size, 1);
  await assertFails(admin.doc("new").set({ customerId: "customer" }));
  await assertFails(admin.doc("example").update({ orderStatus: "Confirmed" }));
  await assertFails(admin.doc("example").delete());
  for (const denied of [
    orders("unverified-owner", { email, email_verified: false, admin: true }),
    orders("store-admin"), orders("claimed", { admin: true }),
    orders("by-email", { email: "admin@example.org" }),
    ...["patelw401@gmail.com", "admin@skmobile.com", "admin.skmobile@gmail.com"]
      .map(email => orders("former-admin", { email })),
    orders("disabled"), orders("stranger"), env.unauthenticatedContext().firestore().collection("orders"),
  ]) {
    await assertFails(denied.get());
    await assertFails(denied.doc("example").get());
  }
  const customer = orders("customer");
  assert.equal((await assertSucceeds(customer.where("customerId", "==", "customer").get())).size, 1);
  await assertFails(customer.get());
  await assertFails(orders("stranger").where("customerId", "==", "customer").get());
});

test("staging review submissions stay pending until verified store owner approves", async t => {
  const [host, port] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
  const env = await initializeTestEnvironment({
    projectId: "demo-staging-product-reviews",
    firestore: {host, port:Number(port), rules:fs.readFileSync("firestore.staging.rules", "utf8")},
  });
  t.after(() => env.cleanup());
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(ctx => ctx.firestore().doc("products/prod_1").set({name:"Test accessory"}));
  const alice = env.authenticatedContext("alice",{firebase:{sign_in_provider:"google.com"}}).firestore();
  const owner = env.authenticatedContext("owner",{
    email_verified:true,email:"skmobileshoppyandelectronics@gmail.com"
  }).firestore();
  const guest = env.unauthenticatedContext().firestore();
  const path="reviews/prod_1_alice";
  const payload = {
    productId:"prod_1", customerId:"alice", author:"Alice",
    rating:5, comment:"Very good", isApproved:false,
    createdAt:firebase.firestore.FieldValue.serverTimestamp()
  };
  await assertFails(guest.doc(path).set(payload));
  await assertFails(alice.doc(path).set({...payload,isApproved:true}));
  await assertSucceeds(alice.doc(path).set(payload));
  await assertFails(guest.doc(path).get());
  await assertFails(alice.doc(path).update({isApproved:true}));
  await assertSucceeds(owner.doc(path).update({isApproved:true}));
  await assertSucceeds(guest.doc(path).get());
});

test("staging notification ownership and immutable content", async t => {
  const [host, port] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
  const env = await initializeTestEnvironment({
    projectId: "demo-notification-security",
    firestore: { host, port: Number(port), rules: fs.readFileSync("firestore.staging.rules", "utf8") },
  });
  t.after(() => env.cleanup());
  await env.clearFirestore();
  const alice = env.authenticatedContext("alice", {email_verified:true}).firestore();
  const bob = env.authenticatedContext("bob", {email_verified:true}).firestore();
  const guest = env.unauthenticatedContext().firestore();
  const unverified = env.authenticatedContext("alice", {email_verified:false, firebase:{sign_in_provider:"password"}}).firestore();
  for (const path of ["notifications", "customers/alice/notifications"]) {
    const ref = db => db.collection(path).doc("test");
    const payload = {customerId:"alice", title:"Test", isRead:false};
    await assertFails(ref(guest).set(payload));
    await assertFails(ref(bob).set(payload));
    await assertFails(ref(alice).set({...payload,customerId:"bob"}));
    await assertFails(ref(alice).set(payload));
    await env.withSecurityRulesDisabled(ctx => ref(ctx.firestore()).set(payload));
    await assertSucceeds(ref(alice).get());
    await assertFails(ref(bob).get());
    await assertFails(ref(guest).get());
    await assertFails(ref(unverified).get());
    await assertFails(ref(bob).update({isRead:true}));
    await assertFails(ref(bob).delete());
    await assertFails(ref(alice).update({title:"Changed"}));
    await assertFails(ref(alice).update({customerId:"bob"}));
    await assertSucceeds(ref(alice).update({isRead:true}));
    await assertFails(ref(alice).update({isRead:false}));
    await assertSucceeds(ref(alice).delete());
  }
});

test("trusted notification IDs cannot be created by clients", async t => {
 const [host,port]=(process.env.FIRESTORE_EMULATOR_HOST||"127.0.0.1:8085").split(":");
 const env=await initializeTestEnvironment({projectId:"demo-trusted-notifications",firestore:{host,port:Number(port),rules:fs.readFileSync("firestore.staging.rules","utf8")}});
 t.after(()=>env.cleanup());
 await env.clearFirestore();
 const alice=env.authenticatedContext("alice",{email_verified:true}).firestore();
 const owner=env.authenticatedContext("owner",{email_verified:true,email:"skmobileshoppyandelectronics@gmail.com"}).firestore();
 const guest=env.unauthenticatedContext().firestore();
 const payload={customerId:"alice",title:"Trusted",isRead:false};
 for(const collection of ["notifications","customers/alice/notifications"]){
  for(const id of ["SERVER_ORD_test_CONFIRMED","SERVER_REP_test_COMPLETED"]){
   const path=collection+"/"+id;
   for(const db of [alice,owner,guest])await assertFails(db.doc(path).set(payload));
   await env.withSecurityRulesDisabled(ctx=>ctx.firestore().doc(path).set(payload));
   await assertSucceeds(alice.doc(path).get());
   await assertFails(alice.doc(path).update({title:"Fake"}));
   await assertSucceeds(alice.doc(path).update({isRead:true}));
  }
 }
});

test("staging repair writes require backend", async t => {
 const [host,port]=(process.env.FIRESTORE_EMULATOR_HOST||"127.0.0.1:8085").split(":");
 const env=await initializeTestEnvironment({projectId:"demo-repair-security",firestore:{host,port:Number(port),rules:fs.readFileSync("firestore.staging.rules","utf8")}});
 t.after(()=>env.cleanup());
 await env.clearFirestore();
 const alice=env.authenticatedContext("alice",{email_verified:true}).firestore();
 const owner=env.authenticatedContext("owner",{email_verified:true,email:"skmobileshoppyandelectronics@gmail.com"}).firestore();
 const bob=env.authenticatedContext("bob",{email_verified:true}).firestore();
 const path="repairBookings/test";
 const payload={customerId:"alice",customerName:"Test",phone:"1234567890",brand:"Test",model:"Test",problem:"Display",repairStatus:"Requested"};
 for(const db of [alice,owner,bob]) await assertFails(db.doc(path).set(payload));
 await env.withSecurityRulesDisabled(ctx=>ctx.firestore().doc(path).set(payload));
 await assertSucceeds(alice.doc(path).get());
 await assertSucceeds(owner.doc(path).get());
 await assertFails(bob.doc(path).get());
 for(const db of [alice,owner,bob]){
  await assertFails(db.doc(path).update({repairStatus:"Completed"}));
  await assertFails(db.doc(path).delete());
 }
});
