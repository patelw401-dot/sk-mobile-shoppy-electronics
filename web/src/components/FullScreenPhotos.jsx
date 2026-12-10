import React,{useEffect,useRef,useState} from 'react';
// Pointer gestures match Android: 1–5x zoom, pan while zoomed, swipe at 1x.
const clamp=(n,lo,hi)=>Math.max(lo,Math.min(hi,n));
const distance=(a,b)=>Math.hypot(a.x-b.x,a.y-b.y);
const point=e=>({x:e.clientX,y:e.clientY});
export default function FullScreenPhotos({photos,index,onIndex,onClose,name}){
 const [view,setView]=useState({scale:1,x:0,y:0}),viewport=useRef(null),gesture=useRef({points:new Map(),start:null,last:null,pinched:false}),transform=useRef(view);
 const apply=(scale,x,y)=>{const rect=viewport.current?.getBoundingClientRect();const s=clamp(scale,1,5),v={scale:s,x:s===1?0:clamp(x,-(rect?.width||0)*(s-1)/2,(rect?.width||0)*(s-1)/2),y:s===1?0:clamp(y,-(rect?.height||0)*(s-1)/2,(rect?.height||0)*(s-1)/2)};transform.current=v;setView(v);};
 useEffect(()=>{apply(1,0,0);gesture.current={points:new Map(),start:null,last:null,pinched:false};},[index]);
 const change=delta=>{if(index+delta>=0&&index+delta<photos.length)onIndex(index+delta);};
 useEffect(()=>{const listener=e=>{if(e.key==='Escape'){e.preventDefault();e.stopPropagation();onClose();}else if(e.key==='ArrowLeft')change(-1);else if(e.key==='ArrowRight')change(1);};document.addEventListener('keydown',listener,true);return()=>document.removeEventListener('keydown',listener,true);},[index,photos.length,onClose]);
 function down(e){const g=gesture.current;if(g.points.size===0){g.start=point(e);g.last=point(e);g.pinched=false;}g.points.set(e.pointerId,point(e));if(g.points.size>1)g.pinched=true;try{e.currentTarget.setPointerCapture(e.pointerId);}catch{}}
 function move(e){const g=gesture.current,previous=g.points.get(e.pointerId);if(!previous)return;const next=point(e),other=[...g.points].find(([id])=>id!==e.pointerId)?.[1];const v=transform.current;g.points.set(e.pointerId,next);
 if(other){const old=distance(previous,other),ratio=old>0?distance(next,other)/old:1,s=clamp(v.scale*ratio,1,5);apply(s,v.x*(s/v.scale)+(next.x-previous.x)/2,v.y*(s/v.scale)+(next.y-previous.y)/2);}
 else if(v.scale>1)apply(v.scale,v.x+next.x-previous.x,v.y+next.y-previous.y);
 g.last=next;}
 function up(e,cancel=false){const g=gesture.current;if(!g.points.has(e.pointerId))return;g.points.delete(e.pointerId);if(!g.points.size&&!cancel&&!g.pinched&&transform.current.scale===1&&g.start){const dx=e.clientX-g.start.x,dy=e.clientY-g.start.y;if(Math.abs(dx)>60&&Math.abs(dx)>Math.abs(dy)*1.4)change(dx<0?1:-1);}if(!g.points.size){g.start=null;g.last=null;g.pinched=false;}}
 return <div role="dialog" aria-modal="true" aria-label="Full screen product photos" className="fixed inset-0 z-[70] bg-black text-white flex flex-col"><header className="flex items-center justify-between p-3"><span>{index+1} / {photos.length}</span><button type="button" className="p-3" onClick={onClose} aria-label="Close full screen photo">✕ Close</button></header>
 <div ref={viewport} className="flex-1 min-h-0 relative overflow-hidden flex items-center justify-center" style={{touchAction:'none'}} onPointerDown={down} onPointerMove={move} onPointerUp={upEvent=>up(upEvent)} onPointerCancel={e=>up(e,true)} onDoubleClick={()=>apply(view.scale>1?1:2,0,0)}>
 <img draggable={false} alt={name+' photo '+(index+1)} src={photos[index]} className="w-full h-full object-contain pointer-events-none select-none" style={{transform:'translate('+view.x+'px,'+view.y+'px) scale('+view.scale+')'}}/></div>
 <div className="flex justify-center gap-4 p-2"><button type="button" disabled={index<=0} onClick={()=>change(-1)}>Previous</button><button type="button" onClick={()=>apply(view.scale-1,0,0)} aria-label="Zoom out">−</button><button type="button" onClick={()=>apply(view.scale+1,0,0)} aria-label="Zoom in">+</button><button type="button" disabled={index>=photos.length-1} onClick={()=>change(1)}>Next</button></div><p className="text-center text-xs p-3">{view.scale>1?'Pinch inward to reset · drag to move':photos.length>1?'Pinch to zoom · swipe for more photos':'Pinch to zoom'}</p></div>;
}
