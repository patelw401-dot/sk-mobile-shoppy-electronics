import React,{useEffect,useRef,useState} from 'react';
import {deliveryItems,checkDeliveryConflict} from '../deliveryQuote';
import {auth} from '../firebase';

const config=import.meta.env;
const production=auth.app.options.projectId==='gen-lang-client-0232823199';
const staging=auth.app.options.projectId==='sk-mobile-staging';
const enabled=production||staging&&config.VITE_RAZORPAY_TEST_PILOT==='true';
const endpoint=production?'https://sk-mobile-production.patelw401.workers.dev':'https://sk-mobile-shoppy-electronics.patelw401.workers.dev';
const mode=production?'live':'test';
const key=uid=>'skm-web-payment-'+mode+'-'+uid;
const validId=id=>/^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/.test(id||'');
export function pendingPayment(uid){if(!uid)return null;try{const value=localStorage.getItem(key(uid));return validId(value)?value:value?'storage-error':null;}catch{return 'storage-error';}}
export async function callPayment(uid,action,payload){
 if(!enabled&&!['recover','verify','pending'].includes(action))throw Error('Checkout not enabled.');
 const user=auth.currentUser;if(!user||user.uid!==uid||!production&&!staging)throw Error('Sign in with the original account.');
 const response=await fetch(endpoint+'/payments/'+mode+'/'+action,{method:'POST',redirect:'error',headers:{'Content-Type':'application/json',Authorization:'Bearer '+await user.getIdToken()},body:JSON.stringify(payload)});
 if(!response.ok){
  const body=await response.json().catch(()=>null);
  if(action==='start')checkDeliveryConflict(response.status,body);
  if(response.status===429||response.status===503&&body?.code==='PAYMENT_DATABASE_LIMIT'){
   const error=Error('Payment database temporarily unavailable. Wait at least 60 seconds before checking again. Do not pay twice.');
   error.paymentRateLimited=true;throw error;
  }
  throw Error('Payment status unavailable. Recover the existing session before trying again.');
 }
 const result=await response.json();
 if(auth.currentUser?.uid!==uid||!result?.data||result.data.testMode!==!production)throw Error('Payment environment or account changed.');
 return result.data;
}
let scriptPromise;
function loadGateway(){
 if(window.Razorpay)return Promise.resolve();
 if(!scriptPromise)scriptPromise=new Promise((resolve,reject)=>{const s=document.createElement('script');s.src='https://checkout.razorpay.com/v1/checkout.js';s.async=true;s.onload=()=>window.Razorpay?resolve():reject(Error('Checkout unavailable'));s.onerror=()=>{scriptPromise=null;s.remove();reject(Error('Checkout could not load'));};document.head.append(s);});
 return scriptPromise;
}
export default function RazorpayPilot({uid,prepare,onQuoteChanged,onPending,onComplete,onlineEnabled=true,codEnabled=false}){
 const [available,setAvailable]=useState(false),[pending,setPending]=useState(()=>pendingPayment(uid)),[busy,setBusy]=useState(false),[message,setMessage]=useState('');
 const [publicCheckout,setPublicCheckout]=useState(false);
 const lock=useRef(false);
 const readyToStart=useRef(false);
 React.useLayoutEffect(()=>{readyToStart.current=!!prepare;return()=>{readyToStart.current=false;};},[prepare]);
 const canPay=useRef(onlineEnabled);
 useEffect(()=>{canPay.current=onlineEnabled;return()=>{canPay.current=false;};},[onlineEnabled]);
 const [checkVersion,setCheckVersion]=useState(0),[checkFailed,setCheckFailed]=useState(false),[checking,setChecking]=useState(false);
 const cooldown=useRef(0);
 useEffect(()=>{cooldown.current=0;},[uid]);
 useEffect(()=>{
  let alive=true;setAvailable(false);setPublicCheckout(false);setPending(pendingPayment(uid));setCheckFailed(false);setChecking(!!uid&&enabled);
  if(uid&&enabled)callPayment(uid,'availability',{}).then(async d=>{
   const remote=await callPayment(uid,'pending',{});
   if(alive){
    if(validId(remote.sessionId)){localStorage.setItem(key(uid),remote.sessionId);setPending(remote.sessionId);}
    setAvailable(d.checkoutEnabled===true);setPublicCheckout(d.publicCheckout===true);setMessage('');
   }
  }).catch(e=>{if(alive){setCheckFailed(true);setMessage(e.message);if(e.paymentRateLimited)cooldown.current=Date.now()+60000;}}).finally(()=>{if(alive)setChecking(false);});
  return()=>{alive=false;};
 },[uid,checkVersion,onlineEnabled]);
 function retryCheck(){
  if(checking||busy)return;
  if(Date.now()<cooldown.current){setMessage('Payment database busy. Wait at least 60 seconds before checking again. Do not pay twice.');return;}
  setCheckVersion(v=>v+1);
 }
 useEffect(()=>{onPending?.(!!pending||busy);},[pending,busy,onPending]);
 function save(id){localStorage.setItem(key(uid),id);if(localStorage.getItem(key(uid))!==id)throw Error('Cannot securely retain payment session.');setPending(id);onPending?.(true);}
 async function finish(result,id,fresh=false){
  if(result.sessionId!==id)throw Error('Session mismatch.');
  if(result.status==='fulfilled'&&typeof result.orderId==='string'&&result.orderId){if(pendingPayment(uid)===id)localStorage.removeItem(key(uid));setPending(null);onPending?.(false);setMessage('Payment and order verified: '+result.orderId);onComplete?.(result.orderId,fresh);}
  else if(result.status==='abandoned'||result.status==='superseded'){if(pendingPayment(uid)===id)localStorage.removeItem(key(uid));setPending(null);onPending?.(false);setMessage('Unused checkout closed safely. You can start a new order.');}
  else if(result.status==='refund_processed'){if(pendingPayment(uid)===id)localStorage.removeItem(key(uid));setPending(null);onPending?.(false);setMessage('Refund processed by gateway; verify actual bank credit.');}
  else if(result.status==='online_disabled')setMessage('Online payment is paused. If money was deducted, check My Orders before trying again.');
  else setMessage('Payment session '+id+' · '+String(result.status||'unresolved')+'. Do not pay again. Contact the shop if recovery cannot resolve it.');
 }
 async function openExisting(s,id,fresh=false){
  if(!canPay.current)throw Error('Online payment is paused.');
  if(s.sessionId!==id||s.status!=='ready'||!Number.isSafeInteger(s.amountPaise)||s.amountPaise<100||s.amountPaise>2147483647||s.currency!=='INR'||!/^order_[A-Za-z0-9]+$/.test(s.gatewayOrderId||'')||!(production?/^rzp_live_[A-Za-z0-9]+$/:/^rzp_test_[A-Za-z0-9]+$/).test(s.clientKeyId||''))throw Error('Checkout session unavailable.');
    await new Promise(resolve=>{
      let handling=false,done=false;
      const end=()=>{if(!done){done=true;resolve();}};
      const rz=new window.Razorpay({key:s.clientKeyId,amount:s.amountPaise,currency:'INR',order_id:s.gatewayOrderId,name:'SK Mobile Shoppy & Electronics',
       handler:async r=>{if(handling||done)return;handling=true;try{if(r.razorpay_order_id!==s.gatewayOrderId)throw Error('Gateway order mismatch. Recover session.');await finish(await callPayment(uid,'verify',{sessionId:id,paymentId:r.razorpay_payment_id,signature:r.razorpay_signature}),id,fresh);}catch(e){setMessage(e.message);}finally{end();}},
       modal:{ondismiss:()=>{if(!handling){setMessage('Checkout closed. Recover the existing session before paying again.');end();}}}});
      rz.on('payment.failed',()=>{setMessage('Payment not confirmed. Close checkout and recover the session.');});
      try{rz.open();}catch(e){setMessage('Checkout did not open. Recover the session.');end();}
    });
 }
 async function recover(){if(lock.current)return;if(Date.now()<cooldown.current){setMessage('Payment database busy. Wait before recovery. Do not pay twice.');return;}lock.current=true;setBusy(true);try{const remote=await callPayment(uid,'pending',{});const id=validId(remote.sessionId)?remote.sessionId:pendingPayment(uid);if(!validId(id))throw Error('No recoverable session on this account. Contact the shop if money was debited.');save(id);const r=await callPayment(uid,'recover',{sessionId:id,releaseUnusedForCod:!onlineEnabled&&codEnabled});if(canPay.current&&r.status==='ready'&&r.clientKeyId){const summary=(r.items||[]).map(i=>i.name+' × '+i.quantity).join(', ');if(window.confirm('Resume existing order only? '+summary+' · ₹'+(r.amountPaise/100).toFixed(2))){await loadGateway();if(!navigator.locks?.request)throw Error('Browser checkout locking unavailable.');await navigator.locks.request(key(uid),{ifAvailable:true},async l=>{if(!l)throw Error('Checkout already open.');await openExisting(r,id);});}else setMessage('Existing session retained. No new payment created.');}else await finish(r,id);}catch(e){if(e.paymentRateLimited)cooldown.current=Date.now()+60000;setMessage(e.message);}finally{setBusy(false);lock.current=false;}}
 async function start(){
  if(!canPay.current||lock.current||!available||!uid||Date.now()<cooldown.current)return;
  lock.current=true;setBusy(true);setMessage('');
  try{
   if(pendingPayment(uid))throw Error('Recover the existing payment first.');
   const payload=prepare?.();if(!payload)return;
   if(!Number.isSafeInteger(payload.total)||payload.total<1||payload.total>21474836)throw Error('Invalid payment amount.');
    if(production&&!publicCheckout&&payload.total>10)throw Error('Live pilot is limited to ₹1–₹10.');
   if(!navigator.locks?.request)throw Error('Use a browser supporting secure checkout locking.');
   await loadGateway();
   await navigator.locks.request(key(uid),{ifAvailable:true},async l=>{
    if(!l||pendingPayment(uid))throw Error('An existing checkout must be recovered first.');
    const remote=await callPayment(uid,'pending',{});if(validId(remote.sessionId)){save(remote.sessionId);throw Error('Recover the existing payment from your other device first.');}
    if(!canPay.current||!readyToStart.current)return;
    const id=crypto.randomUUID();save(id);
    let s;
    try { s=await callPayment(uid,'start',{...payload,publicCheckoutVersion:1,expectedAmountPaise:payload.total*100,deliveryMethod:payload.deliveryType,pinCode:payload.pincode,items:deliveryItems(payload.items),sessionId:id});
    } catch(error) {
     if(error.code==='CHECKOUT_CHANGED' && pendingPayment(uid)===id){
      localStorage.removeItem(key(uid));
      setPending(null);
      onPending?.(false);
      onQuoteChanged?.();
     }
     throw error;
    }
    if(s.sessionId!==id||s.status!=='ready'||s.amountPaise!==payload.total*100||s.currency!=='INR'||!/^order_[A-Za-z0-9]+$/.test(s.gatewayOrderId||'')||!(production?/^rzp_live_[A-Za-z0-9]+$/:/^rzp_test_[A-Za-z0-9]+$/).test(s.clientKeyId||''))throw Error('Server quote changed or checkout not ready. Recover this session.');
    await openExisting(s,id,true);
   });
  }catch(e){if(e.paymentRateLimited){cooldown.current=Date.now()+60000;setAvailable(false);setCheckFailed(true);}setMessage(e.message||'Payment incomplete. Recover before trying again.');}finally{setBusy(false);lock.current=false;}
 }
 if(!uid||(!onlineEnabled&&!pending&&!message)||(!prepare&&!pending&&!available&&!message))return null;
 return <section className="border border-[#333] rounded-xl p-4 space-y-2"><h3 className="font-bold">{onlineEnabled?'Razorpay Online Payment':'Previous payment status'}</h3>{pending?<><p className="text-xs text-amber-300">An existing payment needs reconciliation. Do not place another order for these items.</p><button type="button" className="outline-gold-btn" disabled={busy} onClick={recover}>{onlineEnabled?'Recover payment':codEnabled?'Check payment and close unused checkout':'Check payment status'}</button></>:onlineEnabled&&available&&prepare?<button type="button" className="gold-btn" disabled={busy} onClick={start}>{busy?'Processing…':production?(publicCheckout?'Pay online':'Pay online — approved pilot only'):'Test online payment'}</button>:<p className="text-xs text-gray-400">Online payment currently unavailable. Use another available payment method or contact the shop.</p>}{checkFailed&&!pending&&<button type="button" className="outline-gold-btn" disabled={checking||busy} onClick={retryCheck}>Recheck online payment</button>}{message&&<p role="status" className="text-xs">{message}</p>}</section>;
}
