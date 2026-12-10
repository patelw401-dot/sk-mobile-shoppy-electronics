import React,{useEffect,useState} from 'react';
import { collection, doc, onSnapshot, query, where, updateDoc } from 'firebase/firestore';
import { db } from '../firebase';
import { Bell } from 'lucide-react';

function time(v){return typeof v?.toMillis==='function'?v.toMillis():Number(v)||0;}
export function useCustomerNotifications(uid){
  const [state,setState]=useState({uid:null,local:[],legacy:[],error:false});
  useEffect(()=>{
    setState({uid,local:[],legacy:[],error:false});
    if(!uid)return;
    let active=true;
    const listen=(ref,key)=>onSnapshot(ref,s=>{
      if(!active)return;
      setState(old=>old.uid===uid?{...old,[key]:s.docs.map(d=>({...d.data(),id:d.id,ref:d.ref}))}:old);
    },()=>{if(active)setState(old=>old.uid===uid?{...old,error:true}:old);});
    const stop1=listen(collection(db,'customers',uid,'notifications'),'local');
    const stop2=listen(query(collection(db,'notifications'),where('customerId','==',uid)),'legacy');
    return()=>{active=false;stop1();stop2();};
  },[uid]);
  if(!uid||state.uid!==uid)return {entries:[],unread:0,error:false};
  const byId=new Map();
  for(const n of [...state.legacy,...state.local]){
    const old=byId.get(n.id);
    byId.set(n.id,{...n,refs:[...(old?.refs||[]),n.ref],isRead:old?old.isRead===true&&n.isRead===true:n.isRead===true});
  }
  const entries=[...byId.values()].sort((a,b)=>time(b.timestamp||b.createdAt)-time(a.timestamp||a.createdAt));
  return {entries,unread:entries.filter(n=>!n.isRead).length,error:state.error};
}
export default function NotificationCenter({notifications,onNavigate}){
  const [error,setError]=useState('');
  const [busy,setBusy]=useState(false);
  const {entries,error:loadError}=notifications;
  async function read(n,navigate){
    if(busy)return;
    setBusy(true);setError('');
    try{
      if(!n.isRead)await Promise.all(n.refs.map(ref=>updateDoc(ref,{isRead:true})));
      if(navigate&&['ORDER','REPAIR'].includes(n.type))onNavigate(n.type==='REPAIR'?'my-repairs':'my-orders');
    }catch{setError('Unable to mark notification as read. Try again.');}
    finally{setBusy(false);}
  }
  async function readAll(){
    if(busy)return;
    setBusy(true);setError('');
    try{await Promise.all(entries.filter(n=>!n.isRead).flatMap(n=>n.refs.map(ref=>updateDoc(ref,{isRead:true}))));}
    catch{setError('Some notifications could not be marked read.');}
    finally{setBusy(false);}
  }
  return <section className="container py-6 space-y-4"><div className="flex justify-between items-center gap-2"><h1 className="font-bold text-xl flex gap-2"><Bell/> Notifications</h1><button className="outline-gold-btn" disabled={busy||!entries.some(n=>!n.isRead)} onClick={readAll}>Mark all read</button></div>{(error||loadError)&&<p role="alert">{error||'Some notifications could not be loaded.'}</p>}{!entries.length&&!loadError&&<p>No notifications yet.</p>}{entries.map(n=><article key={n.id} className={'rounded-xl border p-3 space-y-1 '+(n.isRead?'border-[#333]':'border-[#D4AF37]')}><button disabled={busy} className="block text-left w-full" onClick={()=>read(n,true)}><p className="font-bold">{n.title||'Notification'} {!n.isRead&&<span className="text-amber-300 text-xs">New</span>}</p><p className="text-sm whitespace-pre-wrap">{n.message}</p>{time(n.timestamp||n.createdAt)>0&&<p className="text-xs text-gray-400">{new Date(time(n.timestamp||n.createdAt)).toLocaleString('en-IN')}</p>}</button></article>)}</section>;
}