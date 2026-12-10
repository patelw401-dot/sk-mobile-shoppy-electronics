import React,{useEffect,useState} from 'react';
import {collection,query,where,onSnapshot} from 'firebase/firestore';
import {db} from '../firebase';

const demos={'reel-1':'raw://videoplayback','reel-2':'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4','reel-3':'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4','reel-4':'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerFun.mp4'};
const time=v=>v?.toMillis?.()??Number(v??0);
function safeUrl(value){try{const u=new URL(value);return u.protocol==='https:'&&!u.username&&!u.password?u.href:'';}catch{return '';}}
export default function ReelsPage({products=[],onSelectProduct}){
 const [reels,setReels]=useState([]),[error,setError]=useState(''),[loading,setLoading]=useState(true);
 useEffect(()=>onSnapshot(query(collection(db,'reels'),where('isPublished','==',true)),s=>{
   setReels(s.docs.map(d=>({...d.data(),id:d.id})).filter(r=>safeUrl(r.videoUrl)&&demos[r.id]!==r.videoUrl).sort((a,b)=>time(b.uploadedAt)-time(a.uploadedAt)));setLoading(false);setError('');
 },()=>{setReels([]);setLoading(false);setError('Could not load videos.');}),[]);
 return <section className="container py-6 space-y-4"><h1 className="text-2xl font-bold">Reels &amp; Videos</h1>{loading?<p>Loading videos…</p>:error?<p role="alert">{error}</p>:!reels.length?<p>No videos published yet.</p>:<div className="max-w-md mx-auto space-y-5">{reels.map(r=>{const p=products.find(x=>x.id===r.productId&&x.active!==false);return <article key={r.id} className="rounded-xl overflow-hidden border border-[#333] bg-[#141414]"><video controls playsInline preload="none" poster={safeUrl(r.thumbnailUrl)||undefined} src={safeUrl(r.videoUrl)} className="w-full aspect-[9/16] bg-black object-contain"/><div className="p-3 space-y-2"><h2 className="font-bold">{r.title}</h2><p className="text-sm whitespace-pre-wrap">{r.caption}</p>{p&&<button onClick={()=>onSelectProduct?.(p)} className="outline-gold-btn">{p.name} · ₹{Number(p.price).toLocaleString('en-IN')}</button>}</div></article>;})}</div>}</section>;
}
