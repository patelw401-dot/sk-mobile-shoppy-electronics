import React,{useEffect,useState} from 'react';
import {collection,doc,getDocsFromServer,onSnapshot,runTransaction,serverTimestamp} from 'firebase/firestore';
import {auth,db} from '../firebase';

export function useBlocks(user) {
  const [ids,setIds]=useState(null);
  const [error,setError]=useState(false);
  const [retry,setRetry]=useState(0);
  useEffect(()=>{
    setIds(null);
    setError(false);
    if(!user?.emailVerified || user.email!=='skmobileshoppyandelectronics@gmail.com')return;
    return onSnapshot(collection(db,'customerBlocks'),{includeMetadataChanges:true},snapshot=>{
      if(!snapshot.metadata.hasPendingWrites && !snapshot.metadata.fromCache)
        setIds(new Set(snapshot.docs.map(d=>d.id)));
    },()=>{setIds(null);setError(true);});
  },[user?.uid,user?.email,user?.emailVerified,retry]);
  return {ids,error,reload:()=>setRetry(n=>n+1),owner:user?.uid};
}

export function CustomerAction({access,id,name,phone}) {
  const [message,setMessage]=useState('');
  const [busy,setBusy]=useState(false);
  const {owner,ids,error,reload}=access;
  if (!owner || !id || id===owner || id.includes('/')) return null;
  if (!ids) return error ? <button type="button" onClick={reload}>Retry block status</button> : <small>Checking status…</small>;
  const blocked=ids.has(id);
  const action=blocked?'Unblock':'Block';
  async function change(){
    const detail=blocked?'Allow new requests again. Other payment restrictions still apply.':'Stop new orders, payments, repairs and reviews. Existing orders and payment history remain available.';
    if(busy || !window.confirm([action+' customer?',name,phone,'Account: '+id,detail].filter(Boolean).join('\n')))return;
    setBusy(true);setMessage('');
    try {
      const ref=doc(db,'customerBlocks',id);
      await runTransaction(db,async tx=>{
        if(auth.currentUser?.uid!==owner || id===owner)throw Error();
        const snap=await tx.get(ref);
        if(snap.exists()!==blocked)throw Error();
        if(blocked)tx.delete(ref);
        else tx.set(ref,{blockedAt:serverTimestamp()});
      });
    } catch {
      setMessage('Change not confirmed. Check the current status and retry.');
    } finally {setBusy(false);}
  }
  return <div className="my-2 space-y-1">
    {blocked && <span className="mr-2 text-xs text-red-300">Blocked</span>}
    <button type="button" disabled={busy} className={'rounded-lg border px-3 py-2 text-xs font-bold disabled:opacity-50 '+(blocked?'border-green-800 text-green-300':'border-red-900 text-red-300')} onClick={change}>
      {busy?'Saving…':action+' customer'}
    </button>
    {message && <p role="alert" className="text-xs text-red-300">{message}</p>}
  </div>;
}

export default function AdminCustomers({user}) {
  const access=useBlocks(user);
  const [profiles,setProfiles]=useState(null);
  const [search,setSearch]=useState('');
  const [onlyBlocked,setOnlyBlocked]=useState(false);
  const [refresh,setRefresh]=useState(0);
  const [failed,setFailed]=useState(false);
  useEffect(()=>{
    let active=true;
    setFailed(false);setProfiles(null);
    getDocsFromServer(collection(db,'customers')).then(snapshot=>{
      if(active)setProfiles(snapshot.docs.map(d=>{
        const data=d.data();
        return {id:d.id,name:String(data.name||data.displayName||'Customer'),phone:String(data.phoneNumber||data.phone||''),email:String(data.email||'')};
      }));
    }).catch(()=>{if(active)setFailed(true);});
    return ()=>{active=false;};
  },[user.uid,refresh]);
  const rows=new Map((profiles||[]).map(c=>[c.id,c]));
  access.ids?.forEach(id=>{if(!rows.has(id))rows.set(id,{id,name:'Account without customer profile'});});
  const visible=[...rows.values()].filter(c=>c.id!==user.uid && (!onlyBlocked||access.ids?.has(c.id)) &&
    Object.values(c).join(' ').toLowerCase().includes(search.trim().toLowerCase()));
  return <section className="my-6 max-w-3xl space-y-4 text-white">
    <h2 className="text-xl font-bold">Customers</h2>
    <p className="text-sm text-gray-300">Block new orders, payments, repair requests and reviews for one account. Existing orders stay available. For buyers without profiles, open Orders.</p>
    <div className="flex flex-wrap items-center gap-4">
      <input className="min-w-0 flex-1 rounded-lg border border-neutral-700 bg-neutral-900 p-3" type="search" aria-label="Find customer" placeholder="Name, mobile, email or ID" value={search} onChange={e=>setSearch(e.target.value)}/>
      <label><input type="checkbox" checked={onlyBlocked} onChange={e=>setOnlyBlocked(e.target.checked)}/> Blocked only</label>
      <button type="button" className="outline-gold-btn" onClick={()=>{setRefresh(n=>n+1);access.reload();}}>Refresh</button>
    </div>
    {failed && <p role="alert">Profiles unavailable. Refresh to retry.</p>}
    {access.error && <p role="alert">Block status unavailable. Refresh to retry.</p>}
    {!failed&&!access.error&&(!profiles||!access.ids)?<p>Loading…</p>:profiles&&access.ids&&!visible.length?<p>No matching customers.</p>:null}
    {visible.map(c=><div key={c.id} className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-neutral-800 bg-neutral-950 p-4">
      <div className="min-w-0 break-all"><strong>{c.name}</strong><p className="text-sm">{c.phone} {c.email}</p><small className="text-gray-400">{c.id}</small></div>
      <CustomerAction access={access} {...c}/>
    </div>)}
  </section>;
}
