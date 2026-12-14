import {fields, unpack} from './firestore.js';
import {orderNotification} from './orders.js';

const validId = value => typeof value === 'string' && /^[\w.-]{1,128}$/.test(value) && !['.', '..'].includes(value);
const patch = (name, value) => ({update:{name,fields:fields(value)},updateMask:{fieldPaths:Object.keys(value)},currentDocument:{exists:true}});
export function testPaymentsConfigured(env) {
 return !(env.BACKEND_ENV === 'production' || env.FIREBASE_PROJECT_ID !== 'sk-mobile-staging' ||
     env.STAGING_FIREBASE_PROJECT_ID !== 'sk-mobile-staging' || env.FIRESTORE_DATABASE !== '(default)' ||
     env.ENABLE_TEST_PAYMENTS !== 'true' || !/^rzp_test_[A-Za-z0-9]+$/.test(env.RAZORPAY_KEY_ID || '') ||
     typeof env.RAZORPAY_KEY_SECRET !== 'string' || !env.RAZORPAY_KEY_SECRET);
}
function config(env) { if (!testPaymentsConfigured(env)) throw new Error('Test payments unavailable'); }
function eligible(order, uid) {
 if (!order || order.customerId !== uid || order.paymentMethod !== 'Razorpay Test' ||
     order.paymentStatus !== 'Pending' || order.orderStatus !== 'Payment Pending' || order.status !== 'Payment Pending' ||
     !Number.isSafeInteger(order.total) || order.total < 1 || !Number.isSafeInteger(order.total * 100)) throw new Error('Order unavailable');
}
function auth(env) { return 'Basic ' + btoa(env.RAZORPAY_KEY_ID + ':' + env.RAZORPAY_KEY_SECRET); }
function isCapturedPayment(payment, orderId, amount) {
 return /^pay_[A-Za-z0-9]+$/.test(payment?.id || '') && payment.order_id===orderId && payment.amount===amount && payment.currency==='INR' && payment.status==='captured' && payment.captured===true && payment.amount_refunded===0 && payment.refund_status===null;
}
async function provider(env, path, options = {}) {
 const response = await fetch('https://api.razorpay.com/v1/' + path, {...options,headers:{Authorization:auth(env),'Content-Type':'application/json'}});
 if (!response.ok) throw new Error('Payment provider unavailable');
 return response.json();
}
async function receiptFor(orderId) {
 const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode('sk-mobile-test:' + orderId));
 return 'sk_' + [...new Uint8Array(hash)].slice(0, 18).map(x => x.toString(16).padStart(2,'0')).join('');
}
export async function createTestPayment(db, uid, input, env) {
 config(env);
 const orderId = input.orderId;
 if (!validId(orderId)) throw new Error('Invalid order');
 const receipt = await receiptFor(orderId);
 const claim = await db.transaction(async get => {
  const doc = await get('orders', orderId), order = doc && unpack(doc);
  eligible(order, uid);
  if (order.razorpayOrderId) return {writes:[],result:{existing:true,id:order.razorpayOrderId,amount:order.total*100}};
  // An ambiguous provider response requires reconciliation, never a blind retry.
  if (order.razorpayCreateState === 'creating' && order.razorpayReceipt === receipt) return {writes:[],result:{recover:true,amount:order.total*100}};
  if (order.razorpayCreateState) throw new Error('Payment creation requires reconciliation');
  return {writes:[patch(db.name('orders',orderId),{razorpayCreateState:'creating',razorpayReceipt:receipt})],result:{existing:false,amount:order.total*100}};
 });
 if (claim.existing) return {orderId:claim.id,amount:claim.amount,currency:'INR',keyId:env.RAZORPAY_KEY_ID};
 let created;
 if (claim.recover) {
  // Provider search is a substring search. Match the complete receipt, and
  // fail closed for truncated, inconsistent or ambiguous result sets.
  const response = await provider(env,'orders?receipt='+encodeURIComponent(receipt)+'&count=100&skip=0');
  if (response.entity !== 'collection' || !Array.isArray(response.items) || response.count !== response.items.length || response.items.length >= 100) throw new Error('Payment creation requires reconciliation');
  const matches=response.items.filter(item=>item?.receipt===receipt);
  if (matches.length!==1) throw new Error('Payment creation requires reconciliation');
  created=matches[0];
 } else {
  created=await provider(env,'orders',{method:'POST',body:JSON.stringify({amount:claim.amount,currency:'INR',receipt})});
 }
 if (!/^order_[A-Za-z0-9]+$/.test(created.id || '') || created.amount !== claim.amount || created.currency !== 'INR' || created.receipt !== receipt) throw new Error('Invalid provider response');
 await db.transaction(async get => {
  const doc=await get('orders',orderId), order=doc && unpack(doc);
  eligible(order,uid);
  if (order.razorpayReceipt !== receipt || order.total*100 !== claim.amount) throw new Error('Order changed');
  if (order.razorpayCreateState === 'created' && order.razorpayOrderId === created.id) return {writes:[],result:true};
  if (order.razorpayCreateState !== 'creating' || order.razorpayOrderId) throw new Error('Order changed');
  return {writes:[patch(db.name('orders',orderId),{razorpayOrderId:created.id,razorpayCreateState:'created'})],result:true};
 });
 return {orderId:created.id,amount:claim.amount,currency:'INR',keyId:env.RAZORPAY_KEY_ID};
}
export async function verifyTestPayment(db, uid, input, env) {
 config(env);
 if (!validId(input.orderId) || !/^pay_[A-Za-z0-9]+$/.test(input.paymentId || '') || !/^[a-fA-F0-9]{64}$/.test(input.signature || '')) throw new Error('Invalid payment');
 const snapshot=await db.transaction(async get=>{
  const doc=await get('orders',input.orderId), order=doc && unpack(doc);
  if (!order || order.customerId!==uid || order.paymentMethod!=='Razorpay Test') throw new Error('Order unavailable');
  if (order.paymentStatus==='Paid') {
   if(order.razorpayPaymentId!==input.paymentId) throw new Error('Payment mismatch');
   return {writes:[],result:{paid:true}};
  }
  eligible(order,uid);
  if (!/^order_[A-Za-z0-9]+$/.test(order.razorpayOrderId || '') || order.razorpayCreateState!=='created') throw new Error('Payment unavailable');
  return {writes:[],result:{paid:false,id:order.razorpayOrderId,amount:order.total*100}};
 });
 if(snapshot.paid) return {verified:true};
 const key=await crypto.subtle.importKey('raw',new TextEncoder().encode(env.RAZORPAY_KEY_SECRET),{name:'HMAC',hash:'SHA-256'},false,['verify']);
 const signature=Uint8Array.from(input.signature.match(/../g),x=>parseInt(x,16));
 if (!await crypto.subtle.verify('HMAC',key,signature,new TextEncoder().encode(snapshot.id+'|'+input.paymentId))) throw new Error('Invalid signature');
 const payment=await provider(env,'payments/'+input.paymentId);
 // A partially refunded payment can still have status `captured`. Fail closed
 // when refund fields are absent or indicate any refund/reconciliation.
 if(payment.id!==input.paymentId || !isCapturedPayment(payment,snapshot.id,snapshot.amount)) throw new Error('Payment not captured in full');
 return finishPayment(db,uid,input.orderId,input.paymentId,snapshot);
}
async function finishPayment(db,uid,orderId,paymentId,snapshot) {
 return db.transaction(async get=>{
  const doc=await get('orders',orderId), order=doc && unpack(doc);
  if (!order || order.customerId!==uid || order.paymentMethod!=='Razorpay Test') throw new Error('Order unavailable');
  if(order.paymentStatus==='Paid') {
   if(order.razorpayPaymentId!==paymentId) throw new Error('Payment mismatch');
   return {writes:[],result:{verified:true}};
  }
  eligible(order,uid);
  if(order.razorpayCreateState!=='created' || order.razorpayOrderId!==snapshot.id || order.total*100!==snapshot.amount) throw new Error('Order changed');
  const now=Date.now(), history=Array.isArray(order.statusHistory)?order.statusHistory:[];
  const update={paymentStatus:'Paid',razorpayPaymentId:paymentId,orderStatus:'Order Placed',status:'Order Placed',updatedAt:now,statusHistory:[...history,{status:'Order Placed',timestamp:now,note:'Test payment verified',updatedBy:'Server'}]};
  return {writes:[patch(db.name('orders',orderId),update),orderNotification(db,uid,orderId,'Order Placed',now,order)],result:{verified:true}};
 });
}
// Recover a lost client callback using only the authenticated provider API and
// an order ID previously stored by this server. Never trust a client payment ID.
export async function reconcileTestPayment(db,uid,input,env) {
 config(env);
 if(!validId(input.orderId)) throw new Error('Invalid order');
 const snapshot=await db.transaction(async get=>{
  const doc=await get('orders',input.orderId), order=doc && unpack(doc);
  if(!order || order.customerId!==uid || order.paymentMethod!=='Razorpay Test') throw new Error('Order unavailable');
  if(order.paymentStatus==='Paid') return {writes:[],result:{paid:true}};
  eligible(order,uid);
  if(!/^order_[A-Za-z0-9]+$/.test(order.razorpayOrderId || '') || order.razorpayCreateState!=='created') throw new Error('Payment unavailable');
  return {writes:[],result:{paid:false,id:order.razorpayOrderId,amount:order.total*100}};
 });
 if(snapshot.paid) return {verified:true};
 const response=await provider(env,'orders/'+snapshot.id+'/payments');
 if(response.entity!=='collection' || !Array.isArray(response.items) || response.count!==response.items.length || response.items.length>=100) throw new Error('Payment requires reconciliation');
 // Conflicting captured indicators or multiple captured records are ambiguous.
 const captured=response.items.filter(p=>p && (p.status==='captured' || p.captured===true));
 if(captured.length!==1 || !isCapturedPayment(captured[0],snapshot.id,snapshot.amount)) throw new Error('Payment requires reconciliation');
 return finishPayment(db,uid,input.orderId,captured[0].id,snapshot);
}
