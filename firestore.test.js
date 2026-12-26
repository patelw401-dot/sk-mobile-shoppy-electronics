const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const ADMIN_UID = "admin_999";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
    // Pre-populate an admin user record in /admins/admin_999 with security context bypass
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await context.firestore().collection("admins").doc(ADMIN_UID).set({
        uid: ADMIN_UID,
        email: "admin@skmobile.com",
        role: "admin",
        isAdmin: true,
        active: true,
      });
      // Pre-populate a product
      await context.firestore().collection("products").doc("prod_1").set({
        id: "prod_1",
        name: "iPhone 15",
        price: 79999,
        category: "smartphones",
      });
      // Pre-populate an order for Alice
      await context.firestore().collection("orders").doc("order_alice").set({
        id: "order_alice",
        customerId: ALICE_UID,
        customerName: "Alice",
        phone: "9823109313",
        address: "Udgir",
        items: [{ id: "item_1", name: "iPhone 15", price: 79999, quantity: 1 }],
        total: 79999,
        orderStatus: "Order Confirmed",
        paymentStatus: "Pending",
      });
    });
  }
});

test("Public unauthenticated access: can read products, categories, settings; cannot write", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertSucceeds(unauthDb.collection("products").doc("prod_1").get());
  await assertFails(unauthDb.collection("products").doc("prod_2").set({ name: "Fake Phone" }));
  await assertFails(unauthDb.collection("orders").doc("order_alice").get());
  await assertFails(unauthDb.collection("orders").doc("order_unauth").set({ customerName: "Hacker" }));
});

test("Customer cannot create order for another user", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  // Alice tries to create order with Bob's customerId
  await assertFails(
    aliceDb.collection("orders").doc("order_for_bob").set({
      id: "order_for_bob",
      customerId: BOB_UID, // Mismatched customerId!
      customerName: "Bob",
      phone: "9823109313",
      address: "Udgir Market",
      items: [{ id: "p1", name: "Case", price: 499, quantity: 1 }],
      total: 499,
      orderStatus: "Pending",
      paymentStatus: "Pending",
    })
  );
});

test("Customers must use server checkout to create orders", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb.collection("orders").doc("order_alice_new").set({
      id: "order_alice_new",
      customerId: ALICE_UID,
      customerName: "Alice",
      phone: "9823109313",
      address: "Udgir Market",
      items: [{ id: "p1", name: "Case", price: 499, quantity: 1 }],
      total: 499,
      orderStatus: "Order Confirmed",
      paymentStatus: "Pending",
    })
  );
});

test("Customer cannot create an order marked paid", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("orders").doc("order_paid").set({
    customerId: ALICE_UID,
    customerName: "Alice",
    phone: "9823109313",
    address: "Udgir Market",
    items: [{ id: "prod_1", price: 79999, quantity: 1 }],
    total: 79999,
    orderStatus: "Order Placed",
    paymentStatus: "Paid",
  }));
});

test("Unverified allowlisted email has no admin access", async () => {
  const unverifiedDb = testEnv.authenticatedContext("unverified", {
    email: "patelw401@gmail.com",
    email_verified: false,
  }).firestore();
  await assertFails(unverifiedDb.collection("orders").doc("order_alice").get());
});

test("Customer cannot create order with unpermitted initial status or missing required fields", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  // Trying to set initial status to Delivered
  await assertFails(
    aliceDb.collection("orders").doc("order_invalid_status").set({
      id: "order_invalid_status",
      customerId: ALICE_UID,
      customerName: "Alice",
      phone: "9823109313",
      address: "Udgir Market",
      items: [{ id: "p1", name: "Case", price: 499, quantity: 1 }],
      total: 499,
      orderStatus: "Delivered", // Invalid initial status!
      paymentStatus: "Pending",
    })
  );

  // Missing address or items
  await assertFails(
    aliceDb.collection("orders").doc("order_missing_items").set({
      id: "order_missing_items",
      customerId: ALICE_UID,
      customerName: "Alice",
      phone: "9823109313",
      address: "",
      items: [],
      total: 499,
      orderStatus: "Pending",
      paymentStatus: "Pending",
    })
  );
});

test("Customer CANNOT update or delete their order (cannot change payment status or order fields)", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  // Alice tries to mark payment as Paid or change order status
  await assertFails(
    aliceDb.collection("orders").doc("order_alice").update({
      paymentStatus: "Paid",
    })
  );
  await assertFails(aliceDb.collection("orders").doc("order_alice").delete());
});

test("Customer can only read their own orders; other customer cannot read", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(aliceDb.collection("orders").doc("order_alice").get());
  await assertFails(bobDb.collection("orders").doc("order_alice").get());
});

test("Customer cannot create repair booking for another user", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb.collection("repairBookings").doc("rep_bob").set({
      id: "rep_bob",
      customerId: BOB_UID, // Mismatch
      customerName: "Bob",
      phone: "9823109313",
      brand: "Apple",
      model: "iPhone 13",
      problem: "Battery",
      repairStatus: "Requested",
    })
  );
});

test("Customer can create repair booking for themselves with valid fields", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertSucceeds(
    aliceDb.collection("repairBookings").doc("rep_alice").set({
      id: "rep_alice",
      customerId: ALICE_UID,
      customerName: "Alice",
      phone: "9823109313",
      brand: "Apple",
      model: "iPhone 13",
      problem: "Battery",
      repairStatus: "Appointment Booked",
    })
  );
});

test("Customer CANNOT update or delete repair bookings (protected repair fields)", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb.collection("repairBookings").doc("rep_alice").update({
      repairStatus: "Completed",
      estimatedCost: "₹0",
    })
  );
  await assertFails(aliceDb.collection("repairBookings").doc("rep_alice").delete());
});

test("Customer profile: Alice can manage own profile, but cannot tamper with Bob or set isAdmin", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  // Alice updates her own profile
  await assertSucceeds(
    aliceDb.collection("customers").doc(ALICE_UID).set({
      uid: ALICE_UID,
      name: "Alice Patil",
      phoneNumber: "+919823109313",
    })
  );

  // Alice attempts privilege escalation to admin
  await assertFails(
    aliceDb.collection("customers").doc(ALICE_UID).set({
      uid: ALICE_UID,
      name: "Alice Patil",
      isAdmin: true, // Forbidden!
    })
  );

  // Alice attempts to write to Bob's customer doc
  await assertFails(
    aliceDb.collection("customers").doc(BOB_UID).set({
      uid: BOB_UID,
      name: "Fake Bob",
    })
  );

  // Alice attempts to write to /admins collection
  await assertFails(
    aliceDb.collection("admins").doc(ALICE_UID).set({
      uid: ALICE_UID,
      email: "alice@hacker.com",
      role: "admin",
      isAdmin: true,
      active: true,
    })
  );
});

test("Admin user can read and manage orders, repair bookings, and catalog", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: "skmobileshoppyandelectronics@gmail.com", email_verified: true }).firestore();
  await assertSucceeds(adminDb.collection("orders").doc("order_alice").get());
  await assertSucceeds(
    adminDb.collection("orders").doc("order_alice").update({
      orderStatus: "Delivered",
    })
  );
  await assertSucceeds(
    adminDb.collection("products").doc("prod_new").set({
      id: "prod_new",
      name: "Samsung Galaxy S24",
      price: 69999,
    })
  );
});

test("Owner-only Auth: former allowlisted Gmail and normal customers denied admin", async () => {
  // Authorized Gmail allowlist user: patelw401@gmail.com
  const authorizedGoogleAdminDb = testEnv.authenticatedContext("patel_uid", { email: "patelw401@gmail.com", email_verified: true }).firestore();
  await assertFails(authorizedGoogleAdminDb.collection("orders").doc("order_alice").get());
  await assertFails(
    authorizedGoogleAdminDb.collection("products").doc("prod_patel").set({
      id: "prod_patel",
      name: "Pixel 9 Pro",
      price: 109999,
    })
  );

  // Authorized Store Owner account: skmobileshoppyandelectronics@gmail.com
  const storeOwnerDb = testEnv.authenticatedContext("owner_uid", { email: "skmobileshoppyandelectronics@gmail.com", email_verified: true }).firestore();
  await assertSucceeds(storeOwnerDb.collection("orders").doc("order_alice").get());
  await assertSucceeds(
    storeOwnerDb.collection("products").doc("prod_owner").set({
      id: "prod_owner",
      name: "Samsung Galaxy S24 Ultra",
      price: 129999,
    })
  );

  // Normal Customer Google user: customer@gmail.com (NOT in allowlist)
  const regularCustomerGoogleDb = testEnv.authenticatedContext("customer_uid", { email: "customer@gmail.com" }).firestore();
  // Cannot read Alice's orders
  await assertFails(regularCustomerGoogleDb.collection("orders").doc("order_alice").get());
  // Cannot write products or admin documents
  await assertFails(
    regularCustomerGoogleDb.collection("products").doc("prod_hacker").set({
      id: "prod_hacker",
      name: "Malicious Product",
      price: 1,
    })
  );
  await assertFails(
    regularCustomerGoogleDb.collection("admins").doc("customer_uid").set({
      role: "admin",
      isAdmin: true,
    })
  );
});


// ---------------------------------------------------------------------------
// Web <-> Android sync: stock bookkeeping, canonical order payload
// ---------------------------------------------------------------------------
test("Canonical orders also require server checkout", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb.collection("orders").doc("order_canonical").set({
      id: "order_canonical",
      customerId: ALICE_UID,
      customerName: "Alice",
      phone: "9823109313",
      address: "Udgir Market",
      pinCode: "413517",
      deliveryMethod: "Store Pickup (Udgir Showroom)",
      items: [{ id: "prod_1", name: "iPhone 15", price: 79999, quantity: 1 }],
      subtotal: 79999,
      deliveryCharge: 0,
      total: 79999,
      orderStatus: "Order Placed",
      paymentStatus: "Pending",
      stockTracking: true,
      stockDeducted: false,
    })
  );
});

test("Customer cannot create an order that claims stock was already deducted", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb.collection("orders").doc("order_fake_stock").set({
      id: "order_fake_stock",
      customerId: ALICE_UID,
      customerName: "Alice",
      phone: "9823109313",
      address: "Udgir Market",
      items: [{ id: "prod_1", name: "iPhone 15", price: 79999, quantity: 1 }],
      total: 79999,
      orderStatus: "Order Placed",
      paymentStatus: "Pending",
      stockTracking: true,
      stockDeducted: true, // must be rejected
    })
  );
});

test("Customers must use stock-aware cancellation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb.collection("orders").doc("order_alice").update({
      orderStatus: "Cancelled",
      stockDeducted: false,
    })
  );
  await assertFails(
    aliceDb.collection("orders").doc("order_alice").update({
      orderStatus: "Cancelled",
      cancellationReason: "Changed my mind",
      updatedAt: new Date(),
      statusHistory: [{ status: "Cancelled", timestamp: Date.now(), note: "Cancelled by customer", updatedBy: "Customer" }],
    })
  );
});

test("Even admins must use the backend to change order stock flags", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: "skmobileshoppyandelectronics@gmail.com", email_verified: true }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("products").doc("prod_1").update({ stock: 9999 }));
  await assertFails(adminDb.runTransaction(async (tx) => {
    const productRef = adminDb.collection("products").doc("prod_1");
    const orderRef = adminDb.collection("orders").doc("order_alice");
    await tx.get(productRef);
    await tx.get(orderRef);
    tx.update(productRef, { stock: 4, inStock: true });
    tx.update(orderRef, { stockDeducted: true });
  }));
});

test("Repair pricing settings/repair_pricing allows public read and admin-only write", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: "skmobileshoppyandelectronics@gmail.com", email_verified: true }).firestore();

  const payload = {
    services: [
      { id: "rep-1", title: "Display Replacement", estimatedStartingPrice: 1799, turnaroundTime: "30 - 60 Minutes", iconType: "display" }
    ],
    pricesById: { "rep-1": 1799 },
    updatedAt: new Date(Date.now() - 1000),
  };

  await assertFails(unauthDb.collection("settings").doc("repair_pricing").set(payload));
  await assertFails(aliceDb.collection("settings").doc("repair_pricing").set(payload));
  await assertSucceeds(adminDb.collection("settings").doc("repair_pricing").set(payload));
  await assertSucceeds(unauthDb.collection("settings").doc("repair_pricing").get());
  await assertSucceeds(aliceDb.collection("settings").doc("repair_pricing").get());
});

test("Shop info settings/shop_info allows public read and admin-only write", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: "skmobileshoppyandelectronics@gmail.com", email_verified: true }).firestore();

  const payload = {
    shopName: "SK Mobile Shoppy and Electronics",
    phoneNumber: "+91 9823109313",
    whatsappNumber: "+91 9823109313",
    email: "skmobileshoppyandelectronics@gmail.com",
    address: "Near Nagar Parishad Office, Station Road, Udgir, Maharashtra",
    pincode: "413517",
    openingHours: "9:30 AM – 9:30 PM (Open All 7 Days)",
    services: ["Mobile repair", "New 5G mobile phones"],
    googleMapsUrl: "https://maps.google.com/?q=SK+Mobile+Udgir",
    updatedAt: new Date(Date.now() - 1000),
  };

  await assertFails(unauthDb.collection("settings").doc("shop_info").set(payload));
  await assertFails(aliceDb.collection("settings").doc("shop_info").set(payload));
  await assertSucceeds(adminDb.collection("settings").doc("shop_info").set(payload));
  await assertSucceeds(unauthDb.collection("settings").doc("shop_info").get());
  await assertSucceeds(aliceDb.collection("settings").doc("shop_info").get());
});



test("Inactive admin records grant no administrator privileges", async () => {
  await testEnv.withSecurityRulesDisabled(async context => {
    await context.firestore().collection("admins").doc("disabled_admin").set({
      isAdmin: true, active: false,
    });
  });
  const disabled = testEnv.authenticatedContext("disabled_admin").firestore();
  await assertFails(disabled.collection("orders").doc("order_alice").get());
});

test("Only published reels and approved reviews are public", async () => {
  await testEnv.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await Promise.all([
      db.collection("reels").doc("public").set({ isPublished: true, likesCount: 0 }),
      db.collection("reels").doc("draft").set({ isPublished: false }),
      db.collection("reviews").doc("approved").set({ isApproved: true }),
      db.collection("reviews").doc("pending").set({ isApproved: false }),
    ]);
  });
  const publicDb = testEnv.unauthenticatedContext().firestore();
  const customerDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertSucceeds(publicDb.collection("reels").where("isPublished", "==", true).get());
  await assertFails(publicDb.collection("reels").doc("draft").get());
  await assertSucceeds(publicDb.collection("reviews").where("isApproved", "==", true).get());
  await assertFails(publicDb.collection("reviews").doc("pending").get());
  await assertFails(customerDb.collection("reels").doc("public").update({ likesCount: 50 }));
  await assertSucceeds(customerDb.collection("reels").doc("public").update({ likesCount: 1 }));
});

test("Google customer order history queries are restricted to the signed-in UID", async () => {
  const orders = testEnv.authenticatedContext(ALICE_UID, {
    firebase: { sign_in_provider: "google.com" },
  }).firestore().collection("orders");
  const result = await assertSucceeds(orders.where("customerId", "==", ALICE_UID).get());
  require("node:assert/strict").deepEqual(result.docs.map(doc => doc.id), ["order_alice"]);
  await assertFails(orders.where("customerId", "==", BOB_UID).get());
  await assertFails(orders.get());
});

test("Legacy admin record and custom claim cannot grant admin privileges", async () => {
  for (const claims of [{}, {admin:true}, {email:"admin@skmobile.com",email_verified:true}]) {
    const db = testEnv.authenticatedContext(ADMIN_UID, claims).firestore();
    await assertFails(db.collection("orders").doc("order_alice").get());
  }
});

test("Legacy customer notifications and server-generated IDs remain distinct", async () => {
  const db = testEnv.authenticatedContext(ALICE_UID).firestore();
  const data = { customerId: ALICE_UID, isRead: false };
  for (const path of ["notifications", "customers/" + ALICE_UID + "/notifications"]) {
    await assertSucceeds(db.collection(path).doc("legacy_client_id").set(data));
    await assertFails(db.collection(path).doc("SERVER_ORD_example_CONFIRMED").set(data));
  }
});

test("Purchase costs are owner-only; order cost is immutable and requires paid delivery", async () => {
  const owner = testEnv.authenticatedContext(ADMIN_UID, {email:"skmobileshoppyandelectronics@gmail.com", email_verified:true}).firestore();
  const customer = testEnv.authenticatedContext(ALICE_UID).firestore();
  const publicDb = testEnv.unauthenticatedContext().firestore();
  // Compat Firestore references accept the compat server timestamp sentinel.
  const firebase = require("firebase/compat/app");
  require("firebase/compat/firestore");
  const timestamp = () => firebase.firestore.FieldValue.serverTimestamp();
  const productCost = {unitCostPaise:12345, updatedAt:timestamp(), updatedBy:ADMIN_UID};
  await assertSucceeds(owner.collection("productCosts").doc("prod_1").set(productCost));
  await assertSucceeds(owner.collection("productCosts").doc("prod_1").get());
  await assertFails(customer.collection("productCosts").doc("prod_1").get());
  await assertFails(publicDb.collection("productCosts").get());
  await assertFails(customer.collection("productCosts").doc("prod_1").set(productCost));
  await assertFails(owner.collection("productCosts").doc("prod_1").set({...productCost,unitCostPaise:-1}));
  const record = {costPaise:10000,recordedAt:timestamp(),recordedBy:ADMIN_UID};
  await assertFails(owner.collection("orderCosts").doc("order_alice").set(record));
  await testEnv.withSecurityRulesDisabled(async ctx => {
    await ctx.firestore().collection("orders").doc("order_alice").update({
      orderStatus:"Delivered", paymentStatus:"Paid", paymentCollectedBy:ADMIN_UID, paymentCollectedAt:123456
    });
  });
  await assertSucceeds(owner.collection("orderCosts").doc("order_alice").set(record));
  await assertFails(customer.collection("orderCosts").doc("order_alice").get());
  await assertFails(publicDb.collection("orderCosts").get());
  await assertFails(owner.collection("orderCosts").doc("order_alice").update({costPaise:1}));
  await assertFails(owner.collection("orderCosts").doc("order_alice").delete());
});


test("Shop expenses are owner-only, validated and immutable", async () => {
  const owner = testEnv.authenticatedContext(ADMIN_UID, {email:"skmobileshoppyandelectronics@gmail.com",email_verified:true}).firestore();
  const customer = testEnv.authenticatedContext(ALICE_UID).firestore();
  const unverified = testEnv.authenticatedContext(ADMIN_UID, {email:"skmobileshoppyandelectronics@gmail.com",email_verified:false}).firestore();
  const firebase = require("firebase/compat/app");
  require("firebase/compat/firestore");
  const entry = {amountPaise:12500,category:"Rent",note:"Test",expenseAt:firebase.firestore.Timestamp.fromMillis(1000),recordedAt:firebase.firestore.FieldValue.serverTimestamp(),recordedBy:ADMIN_UID};
  const ref = owner.collection("shopExpenses").doc("expense1");
  await assertSucceeds(ref.set(entry));
  await assertSucceeds(ref.get());
  await assertSucceeds(owner.collection("shopExpenses").limit(10).get());
  await assertFails(customer.collection("shopExpenses").doc("expense1").get());
  await assertFails(customer.collection("shopExpenses").get());
  await assertFails(unverified.collection("shopExpenses").get());
  await assertFails(testEnv.unauthenticatedContext().firestore().collection("shopExpenses").get());
  await assertFails(customer.collection("shopExpenses").doc("bad").set(entry));
  await assertFails(owner.collection("shopExpenses").doc("bad").set({...entry,amountPaise:0}));
  await assertFails(owner.collection("shopExpenses").doc("bad").set({...entry,category:"Invalid"}));
  await assertFails(owner.collection("shopExpenses").doc("bad").set({...entry,recordedBy:ALICE_UID}));
  await assertFails(owner.collection("shopExpenses").doc("bad").set({...entry,expenseAt:firebase.firestore.Timestamp.fromMillis(Date.now()+86400000)}));
  await assertFails(ref.update({amountPaise:1}));
  const correction = {voidedAt:firebase.firestore.FieldValue.serverTimestamp(),voidedBy:ADMIN_UID,voidReason:"Duplicate invoice"};
  await assertFails(customer.collection("shopExpenses").doc("expense1").update(correction));
  await assertFails(ref.update({...correction,amountPaise:1}));
  await assertFails(ref.update({...correction,voidReason:""}));
  await assertSucceeds(ref.update(correction));
  await assertFails(ref.update({...correction,voidReason:"Second correction"}));
  await assertFails(ref.delete());
});

test("COD restrictions are server-owned even for the signed in customer", async () => {
  const ref = testEnv.authenticatedContext(ALICE_UID).firestore().collection("codRestrictions").doc(ALICE_UID);
  await assertFails(ref.set({orderId: "fake"}));
  await testEnv.withSecurityRulesDisabled(async ctx => {
    await ctx.firestore().collection("codRestrictions").doc(ALICE_UID).set({orderId: "test"});
  });
  await assertFails(ref.get());
  await assertFails(ref.delete());
  await assertFails(ref.update({orderId: "other"}));
});

test('only the verified shop owner manages account blocks and unblocking restores requests',async()=>{
  const {serverTimestamp}=require('firebase/firestore');
  const owner=testEnv.authenticatedContext(ADMIN_UID,{email:'skmobileshoppyandelectronics@gmail.com',email_verified:true}).firestore();
  const alice=testEnv.authenticatedContext(ALICE_UID).firestore();
  const block=owner.collection('customerBlocks').doc(ALICE_UID);
  const forbidden=alice.collection('customerBlocks').doc(ALICE_UID);
  const review=alice.collection('reviews').doc('my-review');
  const repair=alice.collection('repairBookings').doc('new-repair');
  const data={id:'new-repair',customerId:ALICE_UID,customerName:'Alice',phone:'9876543210',brand:'A',model:'B',problem:'Screen',repairStatus:'Requested'};
  await assertFails(forbidden.set({blockedAt:serverTimestamp()}));
  await assertFails(owner.collection('customerBlocks').doc(ADMIN_UID).set({blockedAt:serverTimestamp()}));
  await assertSucceeds(block.set({blockedAt:serverTimestamp()}));
  await assertSucceeds(owner.collection('customerBlocks').get());
  await assertFails(forbidden.get());
  await assertFails(forbidden.delete());
  await assertFails(review.set({author:'Alice',comment:'Nice'}));
  await assertFails(repair.set(data));
  await assertSucceeds(alice.collection('orders').doc('order_alice').get());
  await assertSucceeds(block.delete());
  await assertSucceeds(review.set({author:'Alice',comment:'Nice'}));
  await assertSucceeds(repair.set(data));
});
