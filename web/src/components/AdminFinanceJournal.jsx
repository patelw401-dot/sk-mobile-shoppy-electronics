import React,{useState,useEffect} from 'react';
import {collection,doc,getDocsFromServer,getDocFromServer,runTransaction,serverTimestamp} from 'firebase/firestore';
import {db,auth} from '../firebase';
import {financeEntryValid,financeTotals,recordedMargin,parsePaise} from '../financePolicy';
const money=n=>(n/100).toLocaleString('en-IN',{style:'currency',currency:'INR'});
const blank=()=>({kind:'EXPENSE',reference:'',description:'',amount:'',cost:''});
export default function AdminFinanceJournal({uid,productGross,knownOrders,missingOrders}){
 const [form,setForm]=useState(blank),[rows,setRows]=useState(null),[busy,setBusy]=useState(false),[notice,setNotice]=useState('');
 const owner=()=>{const u=auth.currentUser;if(!u||u.uid!==uid||!u.emailVerified||u.email!=='skmobileshoppyandelectronics@gmail.com')throw Error('Owner login required');};
 async function load(){owner();const s=await getDocsFromServer(collection(db,'financeEntries'));owner();const result=s.docs.map(d=>({...d.data(),id:d.id}));financeTotals(result);return result;}
 useEffect(()=>{let active=true;setRows(null);load().then(r=>{if(active)setRows(r);}).catch(()=>{if(active)setNotice('Journal unavailable. Owner access and deployed rules required.');});return()=>{active=false;};},[uid]);
 const entry={kind:form.kind,reference:form.reference.trim(),description:form.description.trim(),amountPaise:parsePaise(form.amount),costPaise:form.kind==='EXPENSE'?0:parsePaise(form.cost)};
 const totals=rows!==null?financeTotals(rows):null;
 const field=(k,v)=>setForm(old=>({...old,[k]:v}));
 async function refresh(){if(busy)return;setBusy(true);try{setRows(await load());setNotice('Journal refreshed.');}catch{setRows(null);setNotice('Journal unavailable. Retry.');}finally{setBusy(false);}}
 async function save(){
  if(busy||!financeEntryValid(entry)||!window.confirm('Confirm permanent record '+entry.kind+'-'+entry.reference+'? Verify actual receipt first.'))return;
  setBusy(true);
  try{
   owner();const ref=doc(db,'financeEntries',entry.kind+'-'+entry.reference);
   await runTransaction(db,async tx=>{owner();const prev=await tx.get(ref);
    if(prev.exists()){if(!Object.entries(entry).every(([k,v])=>prev.data()[k]===v))throw Error('Reference already recorded.');return;}
    if(entry.kind==='REPAIR'){const repair=await tx.get(doc(db,'repairBookings',entry.reference));if(repair.data()?.repairStatus!=='Delivered')throw Error('Delivered repair required.');}
    tx.set(ref,{...entry,recordedAt:serverTimestamp(),recordedBy:uid});
   });
   owner();const saved=await getDocFromServer(ref);owner();
   if(!saved.exists()||!Object.entries(entry).every(([k,v])=>saved.data()[k]===v))throw Error('Not confirmed.');
   setRows(await load());setForm(blank());setNotice('Saved and confirmed on server.');
  }catch{setNotice('Record not confirmed. Refresh and retry with the same reference; check delivered repair status and permissions.');}finally{setBusy(false);}
 }
 return <section className="space-y-3 border border-[#333] p-3 rounded-xl"><h3 className="font-bold">Owner financial journal — all time</h3>
 <p className="text-xs">Actual owner-entered expenses, full repair receipts and bank statement-confirmed settlements. This does not change orders, stock or gateway state.</p>
 {totals&&<><div className="grid grid-cols-2 gap-2">{[['Operating expenses',totals.expenses],['Repair receipts',totals.repairReceipts],['Repair direct costs',totals.repairCosts],['Repair recorded margin',totals.repairReceipts-totals.repairCosts],['Manual bank deposits',totals.bankDeposits],['Recorded gateway fees',totals.gatewayFees],['Recorded margin after journal costs',productGross==null?null:recordedMargin(totals,productGross)]].map(([label,n])=><div key={label}><p className="text-xs text-gray-400">{label}</p><strong>{n==null?'Unavailable':money(n)}</strong></div>)}</div>
 <p className="text-xs">Partial, not actual net profit. Product costs: {knownOrders} recorded / {missingOrders} missing. Excludes unrecorded costs, tax and unreconciled adjustments. Settlement deposits are not counted again as sales.</p></>}
 <button disabled={busy} onClick={refresh} className="gold-btn">Refresh journal</button>
 {rows!==null&&<><select disabled={busy} className="bg-[#222] p-2 w-full" value={form.kind} onChange={e=>setForm({...blank(),kind:e.target.value})}><option value="EXPENSE">Expense</option><option value="REPAIR">Repair</option><option value="SETTLEMENT">Bank settlement</option></select>
 <p className="text-xs">{form.kind==='REPAIR'?'Use exact delivered booking ID, one full receipt and cost record per booking. No partial payments.':form.kind==='SETTLEMENT'?'Use unique settlement ID after verifying actual bank credit; enter batch fees only once.':'Use unique invoice/reference, excluding repair costs and gateway fees already recorded.'}</p>
 { [['reference','Unique reference / ID'],['description','Description / category'],['amount',form.kind==='REPAIR'?'Full receipt (₹)':form.kind==='SETTLEMENT'?'Bank credit (₹)':'Expense (₹)'],...(form.kind==='EXPENSE'?[]:[['cost',form.kind==='REPAIR'?'Direct cost (₹)':'Gateway fees (₹)']])].map(([k,label])=><label key={k} className="block text-xs">{label}<input disabled={busy} maxLength={k==='description'?200:k==='reference'?100:18} inputMode={['amount','cost'].includes(k)?'decimal':'text'} className="bg-[#222] p-2 w-full" value={form[k]} onChange={e=>field(k,e.target.value)}/></label>)}
 <button disabled={busy||!financeEntryValid(entry)} onClick={save} className="gold-btn">Record actual amount</button>
 <p className="text-xs">Recorded entries: {rows.length}</p>{rows.slice(-10).map(e=><div key={e.id} className="text-xs">{e.kind} · {e.reference} · {money(e.amountPaise)} {e.kind!=='EXPENSE'?' / cost '+money(e.costPaise):''}</div>)}</>}
 {notice&&<p role="status">{notice}</p>}</section>;
}
