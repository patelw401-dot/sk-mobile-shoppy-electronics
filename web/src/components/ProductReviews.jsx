import React, { useEffect, useState } from 'react';
import { addDoc, collection, onSnapshot, query, documentId, orderBy, startAfter, limit, serverTimestamp, updateDoc, doc } from 'firebase/firestore';
import { db, auth } from '../firebase';
import {useApprovedReviews} from './ApprovedReviews';

export default function ProductReviews({product}) {
  const {entries,average,ready,error}=useApprovedReviews(product.id);
  const [rating,setRating]=useState(0);
  const [comment,setComment]=useState('');
  const [busy,setBusy]=useState(false);
  const [message,setMessage]=useState('');
  async function submit(e){
    e.preventDefault();
    if(busy||rating<1||rating>5||!comment.trim())return;
    const user=auth.currentUser;
    if(!user){setMessage('Sign in to submit your review.');return;}
    setBusy(true);setMessage('');
    try{
      await addDoc(collection(db,'reviews'),{productId:product.id,productName:product.name,author:user.displayName?.trim()||'Customer',customerId:user.uid,rating,comment:comment.trim(),isApproved:false,createdAt:serverTimestamp()});
      setComment('');setRating(0);setMessage('Review submitted for admin approval.');
    }catch{setMessage('Could not submit review. Please try again.');}
    finally{setBusy(false);}
  }
  return <section className="p-4 rounded-xl border border-[#333] space-y-3">
    <h2 className="font-bold">Customer Reviews &amp; Ratings</h2>
    {error?<p role="alert">Could not load reviews.</p>:<p className="text-sm text-gray-400">{!ready?'Loading reviews…':average===null?'No approved reviews yet.':average.toFixed(1)+' / 5 · '+entries.length+' approved reviews'}</p>}
    {entries.map(r=><article key={r.id} className="border-b border-[#333] py-2"><p className="font-semibold">{r.author||'Customer'} · {r.rating} ★</p><p className="text-sm whitespace-pre-wrap break-words">{r.comment}</p></article>)}
    <form onSubmit={submit} className="space-y-3"><label className="block text-sm">Your rating</label><div role="group" aria-label="Your rating" className="flex gap-2">{[1,2,3,4,5].map(n=><button key={n} type="button" disabled={busy} aria-label={n+' stars'} aria-pressed={rating===n} onClick={()=>setRating(n)} className={'text-2xl '+(n<=rating?'text-amber-400':'text-gray-500')}>★</button>)}</div>
    <label className="block text-sm">Write your review<textarea required maxLength={1000} value={comment} onChange={e=>setComment(e.target.value)} disabled={busy} className="mt-1 block w-full bg-[#181818] border border-[#444] rounded p-2"/></label>
    <button className="gold-btn" disabled={busy||!rating||!comment.trim()}>{busy?'Submitting…':'Submit review'}</button>
    {message&&<p role="status" className="text-sm">{message}</p>}</form>
  </section>;
}

export function AdminReviews() {
  const [entries,setEntries]=useState([]);
  const [error,setError]=useState('');
  const [busy,setBusy]=useState('');
  const [history, setHistory] = useState([]);
  const [loading, setLoading] = useState(true);
  const [more, setMore] = useState(false);
  useEffect(() => {
    const cursor = history.at(-1);
    const q = query(collection(db,'reviews'), orderBy(documentId()),
      ...(cursor ? [startAfter(cursor)] : []), limit(21));
    setLoading(true);
    setEntries([]);
    setMore(false);
    return onSnapshot(q, s => {
      setEntries(s.docs.slice(0,20).map(d => ({...d.data(), id:d.id})));
      setMore(s.size > 20);
      setError('');
      setLoading(false);
    }, () => {
      setEntries([]);
      setError('Unable to load reviews.');
      setLoading(false);
    });
  }, [history]);
  async function toggle(r){setBusy(r.id);setError('');try{await updateDoc(doc(db,'reviews',r.id),{isApproved:r.isApproved!==true});}catch{setError('Review approval failed.');}finally{setBusy('');}}
  return <section className="space-y-3"><h2 className="text-xl font-bold">Review moderation</h2>{error&&<p role="alert">{error}</p>}<div className="flex gap-3">
    <button className="outline-gold-btn" disabled={loading || !!busy || !history.length} onClick={() => setHistory(h => h.slice(0,-1))}>Previous</button>
    <span>Page {history.length + 1}</span>
    <button className="outline-gold-btn" disabled={loading || !!busy || !more || !entries.length} onClick={() => setHistory(h => [...h, entries.at(-1).id])}>Next</button>
  </div>{loading && <p>Loading reviews…</p>}{!loading&&!entries.length&&!error&&<p>No reviews found.</p>}{entries.map(r=><article key={r.id} className="border border-[#333] p-3 rounded-lg space-y-2"><p className="font-bold">{r.productName||r.productId||'Product'} · {r.rating} ★</p><p>{r.author||'Customer'}</p><p className="whitespace-pre-wrap break-words">{r.comment}</p><p className="text-sm">{r.isApproved===true?'Approved':'Pending / hidden'}</p><button disabled={!!busy} onClick={()=>toggle(r)} className="outline-gold-btn">{busy===r.id?'Saving…':r.isApproved===true?'Hide review':'Approve review'}</button></article>)}</section>;
}