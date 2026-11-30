const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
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
