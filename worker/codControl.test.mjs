import test from 'node:test';
import assert from 'node:assert/strict';
import {createOrder,cancelOrder} from './orders.js';
import {fields,unpack} from './firestore.js';

function fakeDb(){
 const data=new Map([['products/p',{stock:8,price:100,inStock:true,category:'Chargers'}]]);
 return {data,name:(c,i)=>c+'/'+i,async transaction(fn){
  const {writes,result}=await fn(async(c,i)=>data.has(c+'/'+i)?{fields:fields(data.get(c+'/'+i))}:null);
  for(const w of writes){const k=w.update.name;const v=unpack(w.update);data.set(k,w.updateMask?{...data.get(k),...v}:v)}
  return result;
 }};
}
const input={orderId:'o',customerName:'Test',phone:'1234567890',address:'Test address',items:[{id:'p',quantity:1}]};
test('cancellation blocks new offline orders, including pay-on-delivery UPI',async()=>{
 const db=fakeDb();
 await createOrder(db,'customer',input);
 await cancelOrder(db,'customer',{orderId:'o'});
 assert.equal(db.data.get('customers/customer').codBlocked,true);
 assert.equal(db.data.get('products/p').stock,8);
 for(const method of ['Cash on Delivery','UPI / QR Code on Delivery','Razorpay Online']){
  await assert.rejects(createOrder(db,'customer',{...input,orderId:'next',paymentMethod:method}),/pay online/);
 }
 assert.equal(db.data.has('orders/next'),false);
 await createOrder(db,'other',{...input,orderId:'other'});
 db.data.get('customers/customer').codBlocked=false;
 await createOrder(db,'customer',{...input,orderId:'new'});
 await cancelOrder(db,'customer',{orderId:'o'});
 assert.equal(db.data.get('customers/customer').codBlocked,false);
});
test('delivered customer keeps offline eligibility',async()=>{
 const db=fakeDb();
 await createOrder(db,'customer',input);
 const o=db.data.get('orders/o');
 o.status=o.orderStatus='Delivered';
 await assert.rejects(cancelOrder(db,'customer',{orderId:'o'}),/Delivered/);
 await createOrder(db,'customer',{...input,orderId:'next'});
 assert.equal(db.data.get('customers/customer')?.codBlocked,undefined);
});
