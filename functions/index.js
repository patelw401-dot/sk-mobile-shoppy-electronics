const { orderImageUrl } = require('./orderImage');
const { allowedDelivery } = require('./delivery');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
const { onCall, HttpsError } = require('firebase-functions/v2/https');

const db = getFirestore(initializeApp(), 'ai-studio-android-skmobile-a123a057-9048-4d09-88d8-cfb38e18df87');

function text(value, max) {
  return typeof value === 'string' ? value.trim().slice(0, max) : '';
}

function documentId(value) {
  if (typeof value !== 'string' || !/^[\w.-]{1,128}$/.test(value) || value === '.' || value === '..') {
    throw new HttpsError('invalid-argument', 'Invalid document identifier.');
  }
  return value;
}

function authenticated(request) {
  if (!request.auth) throw new HttpsError('unauthenticated', 'Sign in first.');
  if (request.auth.token?.firebase?.sign_in_provider === 'password' && request.auth.token.email_verified !== true) {
    throw new HttpsError('permission-denied', 'Verify your email before continuing.');
  }
  return request.auth;
}

const { priceOffer } = require('./offerPricing');

async function createOrder(request) {
  const { uid } = authenticated(request);
  const input = request.data || {};
  const orderId = documentId(input.orderId);
  const ref = db.collection('orders').doc(orderId);
  const customerName = text(input.customerName, 120);
  const phone = text(input.phone, 30);
  const address = text(input.address, 600);
  if (!customerName || phone.replace(/\D/g, '').length < 10 || !address ||
      !Array.isArray(input.items) || input.items.length < 1 || input.items.length > 50) {
    throw new HttpsError('invalid-argument', 'Check the cart and contact details.');
  }

  const quantities = new Map();
  const requestedItems = input.items.map(item => {
    const id = documentId(item?.id);
    const quantity = item?.quantity;
    if (!Number.isSafeInteger(quantity) || quantity < 1 || quantity > 99) {
      throw new HttpsError('invalid-argument', 'Invalid quantity.');
    }
    quantities.set(id, (quantities.get(id) || 0) + quantity);
    return { id, quantity, color: text(item.color, 80) };
  });

  return db.runTransaction(async transaction => {
    const existing = await transaction.get(ref);
    if (existing.exists) {
      if (existing.get('customerId') !== uid) throw new HttpsError('already-exists', 'Order ID unavailable.');
      return existing.data();
    }

    if ((await transaction.get(db.collection('customerBlocks').doc(documentId(uid)))).exists) {
      throw new HttpsError('permission-denied', 'This account is blocked from new requests. Contact SK Mobile.');
    }
    if ((await transaction.get(db.collection('codRestrictions').doc(documentId(uid)))).exists) {
      throw new HttpsError('failed-precondition', 'Payment on delivery is unavailable after a cancellation. Please pay online.');
    }
    let settings = await transaction.get(db.collection('settings').doc('shop_info'));
    if (!settings.exists) settings = await transaction.get(db.collection('settings').doc('store_config'));
    const enabled = value => value === undefined || value === true || value === 'true' || value === 1;
    if (!enabled(settings.get('codEnabled')) ||
        (input.paymentMethod === 'UPI / QR Code on Delivery' && !enabled(settings.get('upiEnabled')))) {
      throw new HttpsError('failed-precondition', 'This delivery payment method is turned off.');
    }
    const deliveryMethod = allowedDelivery(input.deliveryMethod, {
      homeDelivery: enabled(settings.get('homeDeliveryAvailable')),
      pickup: enabled(settings.get('pickupAvailable'))
    });
    if (!deliveryMethod) throw new HttpsError('failed-precondition', 'Select an available delivery or pickup option.');
    const products = new Map();
    for (const [id, quantity] of quantities) {
      const product = await transaction.get(db.collection('products').doc(id));
      const stock = Number(product.get('stock'));
      const price = Number(product.get('price'));
      if (!product.exists || product.get('isActive') === false || product.get('active') === false || product.get('inStock') === false ||
          !Number.isSafeInteger(stock) || stock < quantity ||
          !Number.isSafeInteger(price) || price < 1) {
        throw new HttpsError('failed-precondition', 'A product is unavailable or has insufficient stock.');
      }
      products.set(id, { product, stock, price });
    }

    const items = requestedItems.map(item => {
      const { product, price } = products.get(item.id);
      return {
        ...item, price, subtotal: price * item.quantity,
        name: product.get('name') || 'Product',
        imageUrl: orderImageUrl(product.data()),
        brand: product.get('brand') || '',
        category: product.get('category') || ''
      };
    });
    const subtotal = items.reduce((sum, item) => sum + item.subtotal, 0);
    if (!Number.isSafeInteger(subtotal) || subtotal > 2147483647) {
      throw new HttpsError('invalid-argument', 'Order total is out of range.');
    }
    const pinCode = text(input.pinCode, 12);
    const now = Date.now();
    let offer = { discount: 0, total: subtotal, offerCampaignId: '', couponCode: '' };
    if (input.couponCode) {
      const campaigns = await transaction.get(db.collection('settings').doc('offer_banners'));
      try { offer = priceOffer(campaigns.get('banners'), input, items, subtotal, now); }
      catch (error) { throw new HttpsError('failed-precondition', error.message, {code:'CHECKOUT_CHANGED'}); }
    }
    const expected = input.total === undefined && text(input.couponCode, 40) ? input.offerExpectedTotal : input.total;
    if (!Number.isSafeInteger(expected) || expected < 1) {
      throw new HttpsError('failed-precondition', 'Update the app and review the checkout total before ordering.');
    }
    if (expected !== offer.total || items.some((item, index) => {
      const shown = input.items[index].expectedPrice;
      return shown !== undefined && shown !== item.price;
    })) {
      throw new HttpsError('failed-precondition', 'Prices changed. Review the new total and confirm again.', {code:'CHECKOUT_CHANGED'});
    }
    const order = {
      id: orderId, orderId, customerId: uid, customerName, phone, address, pinCode,
      pincode: pinCode, city: text(input.city, 100), state: text(input.state, 100),
      deliveryMethod, deliveryType: deliveryMethod, notes: text(input.notes, 800),
      paymentMethod: input.paymentMethod === 'UPI / QR Code on Delivery'
        ? 'UPI / QR Code on Delivery' : 'Cash on Delivery',
      paymentStatus: 'Pending', idempotencyKey: orderId, orderStatus: 'Order Placed', status: 'Order Placed',
      orderDate: new Intl.DateTimeFormat('en-IN', { dateStyle: 'medium', timeZone: 'Asia/Kolkata' }).format(now),
      items, subtotal, ...offer, deliveryCharge: 0,
      stockTracking: true, stockDeducted: true, createdAt: now, updatedAt: now,
      statusHistory: [{ status: 'Order Placed', timestamp: now, note: 'Order placed', updatedBy: 'Customer' }]
    };
    for (const [id, quantity] of quantities) {
      const { product, stock } = products.get(id);
      transaction.update(product.ref, { stock: stock - quantity, inStock: stock > quantity });
    }
    transaction.create(ref, order);
    return order;
  });
}
exports.createStoreOrder = onCall(createOrder);
exports.customerCodStatus = onCall(async request => {
  const {uid} = authenticated(request);
  return {allowed: !(await db.collection('codRestrictions').doc(documentId(uid)).get()).exists};
});
exports.createOfferOrder = onCall(async request => {
  if (!request.data?.couponCode) throw new HttpsError('invalid-argument', 'Coupon required.');
  return createOrder(request);
});

function activeAdminRecord(snapshot) {
  const record = snapshot.data();
  return record != null && record.active !== false &&
    (record.isAdmin ?? ['admin', 'superadmin'].includes(record.role)) === true;
}

// Bind each registry-authorized upload to one object, size and media type.
exports.createReelUpload = onCall(async request => {
  const { uid, token } = authenticated(request);
  const byUid = activeAdminRecord(await db.collection('admins').doc(uid).get());
  const byEmail = !byUid && token.email_verified === true && token.email &&
    activeAdminRecord(await db.collection('admins').doc(token.email).get());
  if (!byUid && !byEmail) throw new HttpsError('permission-denied', 'Active media administrator required.');

  const id = documentId(request.data?.reelId);
  const { size, contentType } = request.data;
  if (!Number.isSafeInteger(size) || size < 1 || size >= 50 * 1024 * 1024 ||
      typeof contentType !== 'string' || !/^video\/[a-z0-9.+-]+$/i.test(contentType)) {
    throw new HttpsError('invalid-argument', 'Choose a video smaller than 50 MB.');
  }
  const downloadToken = require('node:crypto').randomUUID();
  const file = require('firebase-admin/storage').getStorage().bucket().file(`reels/${id}.mp4`);
  const [url] = await file.getSignedUrl({
    version: 'v4', action: 'write', expires: Date.now() + 5 * 60 * 1000, contentType,
    extensionHeaders: {
      'content-length': String(size),
      'x-goog-meta-firebasestoragedownloadtokens': downloadToken
    }
  });
  return { url, downloadToken };
});

exports.cancelStoreOrder = onCall(async request => {
  const { uid, token } = authenticated(request);
  const ref = db.collection('orders').doc(documentId(request.data?.orderId));
  const reason = text(request.data?.reason, 500);
  return db.runTransaction(async transaction => {
    const snapshot = await transaction.get(ref);
    if (!snapshot.exists) throw new HttpsError('not-found', 'Order unavailable.');
    const order = snapshot.data();
    let isAdmin = token.admin === true;
    if (!isAdmin && order.customerId !== uid) {
      const admin = await transaction.get(db.collection('admins').doc(uid));
      const allowed = ['skmobileshoppyandelectronics@gmail.com', 'patelw401@gmail.com',
        'admin@skmobile.com', 'admin.skmobile@gmail.com'];
      isAdmin = activeAdminRecord(admin) || (token.email_verified === true && allowed.includes(token.email));
      if (!isAdmin && token.email_verified === true && token.email) {
        isAdmin = activeAdminRecord(await transaction.get(db.collection('admins').doc(token.email)));
      }
    }
    if (order.customerId !== uid && !isAdmin) throw new HttpsError('permission-denied', 'Order unavailable.');
    const status = order.orderStatus || order.status;
    if (status === 'Cancelled') return { cancelled: true };
    if (status === 'Delivered') throw new HttpsError('failed-precondition', 'Delivered orders cannot be cancelled.');
    const online = (order.paymentGatewayRef && !String(order.paymentGatewayRef).startsWith('COD-')) ||
      /razorpay/i.test(order.paymentMethod) || /^(?:TEST-)?RZP-/.test(ref.id);
    if (online && /ship|out for delivery/i.test(status)) {
      throw new HttpsError('failed-precondition', 'Online order already shipped. Contact the store for a return.');
    }
    const unrestoredItems = [];
    if (order.stockDeducted === true) {
      const quantities = new Map();
      for (const item of order.items) quantities.set(item.id, (quantities.get(item.id) || 0) + item.quantity);
      const products = await transaction.getAll(...Array.from(quantities.keys(), id => db.collection('products').doc(id)));
      for (const product of products) {
        if (product.exists) {
          const p = product.data();
          transaction.update(product.ref, { stock: FieldValue.increment(quantities.get(product.id)),
            inStock: p.archived !== true && p.active !== false && p.isActive !== false });
        } else {
          unrestoredItems.push({id: product.id, quantity: quantities.get(product.id)});
        }
      }
    }
    const now = Date.now();
    if (!isAdmin && order.customerId === uid &&
        ['Cash on Delivery', 'Cash on Delivery (COD)', 'COD', 'UPI / QR Code on Delivery'].includes(order.paymentMethod) &&
        (!order.paymentGatewayRef || String(order.paymentGatewayRef).startsWith('COD-'))) {
      transaction.set(db.collection('codRestrictions').doc(documentId(uid)), { orderId: ref.id, blockedAt: now });
    }
    transaction.update(ref, {
      orderStatus: 'Cancelled', status: 'Cancelled', cancellationReason: reason,
      updatedAt: now, stockDeducted: false,
      ...(unrestoredItems.length ? {unrestoredItems} : {}),
      ...(online && order.paymentGatewayRef && order.paymentStatus === 'Paid' ? {paymentStatus:'Refund Required'} : {}),
      statusHistory: FieldValue.arrayUnion({
        status: 'Cancelled', timestamp: now, note: reason, updatedBy: isAdmin ? 'Admin' : 'Customer'
      })
    });
    return { cancelled: true };
  });
});
