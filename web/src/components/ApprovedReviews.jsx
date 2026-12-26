import React,{createContext,useContext,useEffect,useState,useMemo} from 'react';
import {collection,onSnapshot,query,where} from 'firebase/firestore';
import {db} from '../firebase';
import {approvedRating} from '../productParity';
import {reviewGroups} from '../reviewGroups.js';

const Context = createContext({byProduct:new Map(), register:()=>{}});
function watch(ids, receive) {
  const q = query(collection(db,'reviews'), where('isApproved','==',true), where('productId','in',ids));
  return onSnapshot(q, {includeMetadataChanges:true}, snap => {
    if (snap.metadata.fromCache || snap.metadata.hasPendingWrites) return;
    receive(snap.docs.map(d => ({...d.data(), id:d.id})).filter(r =>
      r.isApproved === true && Number.isInteger(r.rating) && r.rating >= 1 && r.rating <= 5));
  }, () => receive(false));
}
export function ApprovedReviewProvider({children}) {
  const [byProduct, setRows] = useState(new Map());
  const register = useMemo(() => reviewGroups(watch, (ids, rows) => setRows(prev => {
    const next = new Map(prev);
    for (const id of ids) {
      if (rows === null) next.delete(id);
      else next.set(id, rows === false ? false : rows.filter(r => r.productId === id));
    }
    return next;
  })), []);
  return <Context.Provider value={{byProduct,register}}>{children}</Context.Provider>;
}
export function useApprovedReviews(id) {
  const {byProduct, register} = useContext(Context);
  useEffect(() => register(id), [register,id]);
  const entries = byProduct.get(id) || [];
  return {...approvedRating(entries), entries, ready:byProduct.has(id), error:byProduct.get(id) === false};
}
export function RatingLabel({productId}){const r=useApprovedReviews(productId);return <span>{r.error?'Rating unavailable':!r.ready?'Loading ratings…':r.count?r.average.toFixed(1)+' ('+r.count+' ratings)':'Not rated'}</span>;}
