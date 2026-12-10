import React, { useEffect, useState } from 'react';
import { addDoc, collection, onSnapshot, query, where, serverTimestamp, updateDoc, doc } from 'firebase/firestore';
import { db, auth } from '../firebase';

export default function ProductReviews({product}) {
  const [entries,setEntries]=useState([]);
  const [rating,setRating]=useState(0);
  const [comment,setComment]=useState('');
  const [busy,setBusy]=useState(false);
  const [loadError,setLoadError]=useState('');
  const [message,setMessage]=useState('');
  useEffect(()=>{
    setEntries([]);setLoadError('');
    return onSnapshot(query(collection(db,'reviews'),where('productId','==',product.id),where('isApproved','==',true)),s=>{
      setEntries(s.docs.map(d=>({...d.data(),id:d.id})).filter(r=>Number.isInteger(r.rating)&&r.rating>=1&&r.rating<=5));
      setLoadError('');
    },()=>{setEntries([]);setLoadError('Could not load reviews.');});
  },[product.id]);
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
  const average=entries.length?entries.reduce((sum,r)=>sum+r.rating,0)/entries.length:null;
  return <section className="p-4 rounded-xl border border-[#333] space-y-3">
    <h2 className="font-bold">Customer Reviews &amp; Ratings</h2>
    {loadError?<p role="alert">{loadError}</p>:<p className="text-sm text-gray-400">{average===null?'No approved reviews yet.':average.toFixed(1)+' / 5 · '+entries.length+' approved reviews'}</p>}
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
  useEffect(()=>onSnapshot(collection(db,'reviews'),s=>{setEntries(s.docs.map(d=>({...d.data(),id:d.id})));setError('');},()=>{setEntries([]);setError('Unable to load reviews.');}),[]);
  async function toggle(r){setBusy(r.id);setError('');try{await updateDoc(doc(db,'reviews',r.id),{isApproved:r.isApproved!==true});}catch{setError('Review approval failed.');}finally{setBusy('');}}
  return <section className="space-y-3"><h2 className="text-xl font-bold">Review moderation</h2>{error&&<p role="alert">{error}</p>}{!entries.length&&!error&&<p>No reviews found.</p>}{entries.map(r=><article key={r.id} className="border border-[#333] p-3 rounded-lg space-y-2"><p className="font-bold">{r.productName||r.productId||'Product'} · {r.rating} ★</p><p>{r.author||'Customer'}</p><p className="whitespace-pre-wrap break-words">{r.comment}</p><p className="text-sm">{r.isApproved===true?'Approved':'Pending / hidden'}</p><button disabled={!!busy} onClick={()=>toggle(r)} className="outline-gold-btn">{busy===r.id?'Saving…':r.isApproved===true?'Hide review':'Approve review'}</button></article>)}</section>;
}
