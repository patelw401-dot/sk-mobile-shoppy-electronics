import React,{useEffect,useState} from 'react';
import AdminFinanceJournal from './AdminFinanceJournal';
import {collection,doc,onSnapshot,runTransaction,serverTimestamp,getDocFromServer,setDoc} from 'firebase/firestore';
import {db,auth} from '../firebase';
import {receivedOrder as received,cashReceipt,gatewayTotals} from '../accountingPolicy';
const MAX=214748364700;
const amount=n=>Number.isSafeInteger(n)&&n>=0&&n<=MAX;
const money=n=>(n/100).toLocaleString('en-IN',{style:'currency',currency:'INR'});
const timestamp=v=>v?.toMillis?.()??(typeof v==='string'?Date.parse(v):Number(v))??0;
function paise(raw){if(!/^\d+(\.\d{1,2})?$/.test(raw.trim()))throw Error('Enter a valid amount with up to 2 decimal places.');const [whole,fraction='']=raw.trim().split('.');const n=Number(whole)*100+Number(fraction.padEnd(2,'0'));if(!amount(n))throw Error('Amount out of range.');return n;}
function useCollection(name){const [state,setState]=useState({rows:[],ready:false,error:false});useEffect(()=>onSnapshot(collection(db,name),{includeMetadataChanges:true},s=>{if(!s.metadata.fromCache&&!s.metadata.hasPendingWrites)setState({rows:s.docs.map(d=>({...d.data(),id:d.id})),ready:true,error:false});},()=>setState({rows:[],ready:false,error:true})),[name]);return state;}
function assertOwner(uid){const u=auth.currentUser;if(!u||u.uid!==uid||u.emailVerified!==true||u.email!=='skmobileshoppyandelectronics@gmail.com')throw Error('Verified shop owner login required.');}
export default function AdminLedger({currentUser}) {
 const products=useCollection('products'),orders=useCollection('orders'),productCosts=useCollection('productCosts'),orderCosts=useCollection('orderCosts');
 const [productId,setProductId]=useState(''),[orderId,setOrderId]=useState(''),[unit,setUnit]=useState(''),[actual,setActual]=useState(''),[busy,setBusy]=useState(false),[message,setMessage]=useState(''),[period,setPeriod]=useState('all');
 const ledger=Object.fromEntries(productCosts.rows.filter(x=>amount(x.unitCostPaise)).map(x=>[x.id,x.unitCostPaise]));
 const costs=Object.fromEntries(orderCosts.rows.filter(x=>amount(x.costPaise)).map(x=>[x.id,x.costPaise]));
 const uid=currentUser?.uid;
 const start=period==='all'?0:Math.floor((Date.now()+19800000)/86400000)*86400000-19800000-(Number(period)-1)*86400000;
 const paid=orders.rows.filter(o=>received(o)&&timestamp(o.paymentCollectedAt)>=start&&timestamp(o.paymentCollectedAt)<=Date.now());
 const gateway=gatewayTotals(orders.rows,start,Date.now());
 const known=paid.filter(o=>Object.hasOwn(costs,o.id));
 const sales=known.reduce((s,o)=>s+Math.max(0,o.total-Number(o.deliveryCharge??o.deliveryFee??0))*100,0);
 const cost=known.reduce((s,o)=>s+costs[o.id],0);
 const allPaid=orders.rows.filter(received), allKnown=allPaid.filter(o=>Object.hasOwn(costs,o.id));
 const allGross=allKnown.reduce((sum,o)=>sum+Math.max(0,o.total-Number(o.deliveryCharge??o.deliveryFee??0))*100-costs[o.id],0);
 const selected=paid.find(o=>o.id===orderId);
 const suggested=selected?.items?.length&&selected.items.every(i=>Number.isSafeInteger(i.quantity)&&i.quantity>0&&Object.hasOwn(ledger,i.id))?selected.items.reduce((s,i)=>s+ledger[i.id]*i.quantity,0):null;
 async function save(kind){
  if(busy)return;
  setBusy(true);setMessage('');
  try{assertOwner(uid);const id=kind==='product'?productId:orderId,n=paise(kind==='product'?unit:actual);if(!id)throw Error('Select a record.');
   if(kind==='product'){const ref=doc(db,'productCosts',id);await setDoc(ref,{unitCostPaise:n,updatedAt:serverTimestamp(),updatedBy:uid});assertOwner(uid);if((await getDocFromServer(ref)).data()?.unitCostPaise!==n)throw Error('Cost confirmation failed.');}
   else{if(!window.confirm('Record this actual purchase cost permanently?'))return;const ref=doc(db,'orderCosts',id);await runTransaction(db,async tx=>{assertOwner(uid);const order=await tx.get(doc(db,'orders',id));const previous=await tx.get(ref);if(!received(order.data()||{}))throw Error('Only verified delivered paid orders qualify.');if(previous.exists()){if(previous.data().costPaise!==n)throw Error('Actual cost is already recorded.');return;}tx.set(ref,{costPaise:n,recordedAt:serverTimestamp(),recordedBy:uid});});assertOwner(uid);if((await getDocFromServer(ref)).data()?.costPaise!==n)throw Error('Cost confirmation failed.');}
   setMessage('Saved and confirmed on server.');
  }catch(e){setMessage(e.message||'Save failed.');}finally{setBusy(false);}
 }
 if(currentUser?.email!=='skmobileshoppyandelectronics@gmail.com'||!currentUser.emailVerified)return <p>Verified shop owner access only.</p>;
 const states=[products,orders,productCosts,orderCosts];if(states.some(s=>s.error))return <p role="alert">Unable to read the private ledger. No figures available.</p>;if(states.some(s=>!s.ready))return <p>Loading verified ledger…</p>;
 const placed=orders.rows.filter(o=>period==='all'||timestamp(o.createdAt)>=start&&timestamp(o.createdAt)<=Date.now());
 const outstanding=placed.filter(o=>o.orderStatus==='Delivered'&&(!o.paymentStatus||o.paymentStatus==='Pending')&&!o.paymentGatewayRef).reduce((s,o)=>s+(Number(o.total)||0)*100,0);
 const unverified=placed.filter(o=>o.orderStatus==='Delivered'&&!received(o)&&['Paid','Successful'].includes(o.paymentStatus)).reduce((s,o)=>s+(Number(o.total)||0)*100,0);
 return <section className="space-y-4"><h2 className="text-xl font-bold">Private Purchase Costs &amp; Sales Accounting</h2><label>Report period <select className="bg-[#222] p-2" value={period} onChange={e=>{setPeriod(e.target.value);setOrderId('');setActual('');}}>{[['all','All time'],['1','Today'],['7','7 days'],['30','30 days']].map(([v,t])=><option key={v} value={v}>{t}</option>)}</select></label>
 <div className="grid grid-cols-2 md:grid-cols-3 gap-3">{[['Verified cash receipts',paid.filter(cashReceipt).reduce((s,o)=>s+o.total*100,0)],['Razorpay captured (not bank settlement)',gateway.capturedPaise],['Processed refunds on those captures',gateway.refundedPaise],['Refund / cancellation unresolved',gateway.unresolvedPaise],['Delivered unpaid',outstanding],['Unverified delivered payments',unverified],['Recorded merchandise sales',sales],['Actual purchase cost',cost],['Gross profit (recorded orders only)',sales-cost]].map(([label,n])=><div key={label} className="border border-[#333] rounded-xl p-3"><p className="text-xs text-gray-400">{label}</p><p className="font-bold">{money(n)}</p></div>)}</div><p className="text-sm">{known.length} of {paid.length} verified delivered paid orders have actual costs. Captures are not bank deposits. Refund totals refer to the selected capture cohort. Net profit unavailable until all relevant costs and settlements are reconciled.</p>
 <div className="space-y-2 border border-[#333] p-3 rounded-xl"><h3 className="font-bold">Unit purchase cost</h3><select className="bg-[#222] p-2 w-full" value={productId} onChange={e=>{setProductId(e.target.value);setUnit(Object.hasOwn(ledger,e.target.value)?String(ledger[e.target.value]/100):'');}}><option value="">Select product</option>{products.rows.map(p=><option key={p.id} value={p.id}>{p.name} ({p.id})</option>)}</select><label className="block">Cost (₹)<input className="bg-[#222] p-2 w-full" inputMode="decimal" value={unit} onChange={e=>setUnit(e.target.value)}/></label><button disabled={busy||!productId} className="gold-btn" onClick={()=>save('product')}>Save unit cost</button></div>
 <div className="space-y-2 border border-[#333] p-3 rounded-xl"><h3 className="font-bold">Actual order purchase cost</h3><select className="bg-[#222] p-2 w-full" value={orderId} onChange={e=>{setOrderId(e.target.value);setActual(Object.hasOwn(costs,e.target.value)?String(costs[e.target.value]/100):'');}}><option value="">Select delivered paid order</option>{paid.map(o=><option key={o.id} value={o.id}>{o.id} · {money(o.total*100)}</option>)}</select>{suggested!==null&&<p className="text-xs">Suggested current unit costs: {money(suggested)} (verify actual cost).</p>}<input aria-label="Actual order cost in rupees" className="bg-[#222] p-2 w-full" inputMode="decimal" value={actual} disabled={Object.hasOwn(costs,orderId)} onChange={e=>setActual(e.target.value)}/><button disabled={busy||!orderId||Object.hasOwn(costs,orderId)} className="gold-btn" onClick={()=>save('order')}>Record actual cost</button></div>{message&&<p role="status">{message}</p>}<AdminFinanceJournal key={uid} uid={uid} productGross={allGross} knownOrders={allKnown.length} missingOrders={allPaid.length-allKnown.length}/></section>;
}
