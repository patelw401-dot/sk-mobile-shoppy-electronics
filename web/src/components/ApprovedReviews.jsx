import React,{createContext,useContext,useEffect,useState,useMemo} from 'react';
import {collection,onSnapshot,query,where} from 'firebase/firestore';
import {db} from '../firebase';
import {approvedRating} from '../productParity';
const Context=createContext({ready:false,error:false,byProduct:new Map()});
export function ApprovedReviewProvider({children}){
 const [state,setState]=useState({ready:false,error:false,byProduct:new Map()});
 useEffect(()=>onSnapshot(query(collection(db,'reviews'),where('isApproved','==',true)),{includeMetadataChanges:true},snap=>{
  if(snap.metadata.fromCache||snap.metadata.hasPendingWrites)return;
  const byProduct=new Map();
  snap.docs.forEach(d=>{const r={...d.data(),id:d.id};if(typeof r.productId==='string'&&r.isApproved===true&&Number.isInteger(r.rating)&&r.rating>=1&&r.rating<=5){if(!byProduct.has(r.productId))byProduct.set(r.productId,[]);byProduct.get(r.productId).push(r);}});
  setState({ready:true,error:false,byProduct});
 },()=>setState({ready:false,error:true,byProduct:new Map()})),[]);
 return <Context.Provider value={state}>{children}</Context.Provider>;
}
export function useApprovedReviews(id){const state=useContext(Context);return useMemo(()=>{const entries=state.byProduct.get(id)||[];return {...approvedRating(entries),entries,ready:state.ready,error:state.error};},[state,id]);}
export function RatingLabel({productId}){const r=useApprovedReviews(productId);return <span>{r.error?'Rating unavailable':!r.ready?'Loading ratings…':r.count?r.average.toFixed(1)+' ('+r.count+' ratings)':'Not rated'}</span>;}
