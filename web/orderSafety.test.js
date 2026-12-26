import test from 'node:test';
import assert from 'node:assert/strict';
import {reserveDelivery,blockNewOrder} from './src/deliveryRetry.js';
import {checkProductEdit,moveAndDelete,categoryOf} from './src/catalogueSafety.js';
import {deliveryItems} from './src/deliveryQuote.js';
import {createOrder} from '../worker/orders.js';
import {fields,unpack} from '../worker/firestore.js';

function storage(){
  const data=new Map();
  return {data,getItem:k=>data.get(k)??null,setItem:(k,v)=>data.set(k,v),removeItem:k=>data.delete(k)};
}
const payload={customerName:'Test',phone:'1234567890',address:'Sample street',paymentMethod:'Cash on Delivery',items:[{id:'p',quantity:1,price:100}],total:100};
test('delivery retry after lost response and page reload uses a single stock deduction',async()=>{
  const saved=storage();
  const rows=new Map([['products/p',{price:100,category:'cables',stock:1,inStock:true}]]);
  const db={name:(c,i)=>c+'/'+i,async transaction(fn){
    const {writes,result}=await fn(async(c,i)=>rows.has(c+'/'+i)?{fields:fields(rows.get(c+'/'+i))}:null);
    for(const {update} of writes)rows.set(update.name,{...rows.get(update.name),...unpack(update)});
    return result;
  }};
  const send=attempt=>createOrder(db,'u',{...payload,orderId:attempt.id,items:deliveryItems(payload.items)});
  const first=await reserveDelivery('u',payload,saved);
  await send(first);
  const retry=await reserveDelivery('u',structuredClone(payload),saved);
  assert.equal((await send(retry)).id,first.id);
  assert.equal(rows.get('products/p').stock,0);
  assert.equal([...rows.keys()].filter(k=>k.startsWith('orders/')).length,1);
  assert(!JSON.stringify([...saved.data]).includes(payload.address));
  assert.notEqual((await reserveDelivery('other',payload,saved)).id,first.id);
  retry.finish();
  const next=await reserveDelivery('u',payload,saved);
  assert.notEqual(next.id,first.id);
  first.finish();
  assert.equal((await reserveDelivery('u',payload,saved)).id,next.id);
});
test('storage failure blocks a new order before submission',async()=>{
  await assert.rejects(reserveDelivery('u',payload,{getItem:()=>null,setItem(){}}),/Cannot save/);
});
test('zero stock keeps pending checkout and success mounted but blocks new purchases',()=>{
  assert(blockNewOrder({unavailable:true}));
  for(const flag of ['submitting','paymentPending','confirmed'])assert(!blockNewOrder({unavailable:true,[flag]:true}));
  assert(!blockNewOrder({unavailable:false}));
});
test('stale edit cannot recreate a missing or archived item, overwrite stock or undo a transfer',()=>{
  const edit={expectedStock:9,expectedCategory:'cables'};
  assert.throws(()=>checkProductEdit(null,edit),/removed/);
  assert.throws(()=>checkProductEdit({archived:true},edit),/archived/);
  assert.throws(()=>checkProductEdit({stock:9,categorySlug:'audio'},edit),/Category/);
  assert.throws(()=>checkProductEdit({stock:8,category:'cables'},edit),/Stock/);
  checkProductEdit({stock:9,category:'cables'},edit);
  checkProductEdit(null,{});
});
function fixture(){
  const ref=id=>({id});
  const a=ref('cat-a'),b=ref('odd-id'),p=ref('p'),q=ref('q');
  const rows=new Map([[a,{slug:'a'}],[b,{slug:'b'}],[p,{category:'legacy',categorySlug:'a',stock:9}],[q,{category:'a',categorySlug:'other'}]]);
  const snap=r=>({ref:r,id:r.id,exists:()=>rows.has(r),data:()=>rows.get(r)});
  const calls=[];
  const tx={get:snap,update:(r,fields)=>calls.push([r,fields]),delete:r=>calls.push([r])};
  return {rows,a,b,p,q,calls,run:(dest='b')=>moveAndDelete(tx,a,b,[snap(p),snap(q)],'a',dest,1)};
}
test('move uses real target document ID, updates both fields and leaves unrelated stock untouched',async()=>{
  const {run,calls,p,a,b}=fixture();
  assert.equal(await run(),1);
  assert.deepEqual(calls[0],[p,{category:'b',categorySlug:'b',updatedAt:1}]);
  assert.equal(calls[1][0],b);
  assert.ok(calls[1][1].membershipVersion);
  assert.deepEqual(calls[2],[a]);
  assert.equal(categoryOf(calls[0][1]),'b');
});
test('missing destination, source change and unassigned move all stop before deletion',async()=>{
  for(const change of ['target','source','unassigned','concurrent assignment']){
    const {rows,a,b,calls,run}=fixture();
    if(change==='concurrent assignment')rows.set(a,{slug:'a',membershipVersion:'changed'});
    if(change==='target')rows.delete(b);
    if(change==='source')rows.set(a,{slug:'new'});
    await assert.rejects(run(change==='unassigned'?'':'b'));
    assert.deepEqual(calls,[]);
  }
});
