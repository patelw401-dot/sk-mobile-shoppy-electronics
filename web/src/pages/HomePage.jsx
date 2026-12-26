import { bannerImages } from '../bannerImages.js';
import React, { useEffect, useState } from 'react';
import { doc, getDoc, onSnapshot } from 'firebase/firestore';
import { db, DEFAULT_SHOP_INFO, formatShopInfo, fetchCategoriesFromFirestore } from '../firebase';
import ProductCard from '../components/ProductCard';
import AppDownloadSection from '../components/AppDownloadSection';

const titles = { DEALS: "Today's Deals", BEST_SELLERS: 'Best Sellers', NEW_ARRIVALS: 'New Arrivals', UNDER_499: 'Under ₹499', UNDER_999: 'Under ₹999', RECENTLY_VIEWED: 'Recently Viewed' };
const defaults = Object.keys(titles).map(kind => ({ id: kind, kind, enabled: true, limit: 6 }));
const category = p => String(p.categorySlug || p.category || '').trim().toLowerCase().replace(/[_ ]+/g, '-');
const eligible = p => p.active !== false && p.isActive !== false && Number.isSafeInteger(p.price) && p.price > 0 && !/^(smartphones?|mobile-phones?|phones?|old-phones?|pre-owned|repair(-services)?|mobile-repair)$/.test(category(p));
const available = p => eligible(p) && p.inStock !== false && Number(p.stock) > 0;
const millis = v => typeof v?.toMillis === 'function' ? v.toMillis() : Number(v) || 0;
const isActive = (item, now) => (!item.startsAt || now >= Number(item.startsAt)) && (!item.endsAt || now < Number(item.endsAt));
function sectionProducts(s, products, best, recent, now) {
  const kind = s.kind || s.id;
  const visible = products.filter(eligible);
  const stock = visible.filter(available);
  const manual = kind === 'CUSTOM' || (kind !== 'RECENTLY_VIEWED' && (s.mode === 'MANUAL' || (s.mode !== 'AUTOMATIC' && s.manual === true)));
  if (manual) {
    const byId = new Map(stock.map(p => [p.id,p]));
    return [...new Set((Array.isArray(s.selected) ? s.selected : []).filter(x => x && isActive(x,now)).map(x => x.productId))].map(id => byId.get(id)).filter(p => p && (kind !== 'UNDER_499' || p.price < 499) && (kind !== 'UNDER_999' || p.price < 999));
  }
  switch(kind) {
    case 'DEALS': return stock.filter(p => Number(p.originalPrice)>p.price).sort((a,b)=>(1-b.price/b.originalPrice)-(1-a.price/a.originalPrice));
    case 'BEST_SELLERS': return best.length ? best.map(id=>stock.find(p=>p.id===id)).filter(Boolean) : stock.filter(p=>p.isBestSeller || String(p.badge).toLowerCase()==='best seller').sort((a,b)=>(b.reviewCount||0)-(a.reviewCount||0));
    case 'NEW_ARRIVALS': return [...stock].sort((a,b)=>millis(b.createdAt)-millis(a.createdAt) || (b.releaseOrder||0)-(a.releaseOrder||0));
    case 'UNDER_499': return stock.filter(p=>p.price<499).sort((a,b)=>a.price-b.price);
    case 'UNDER_999': return stock.filter(p=>p.price<999).sort((a,b)=>a.price-b.price);
    case 'RECENTLY_VIEWED': return recent.map(id=>visible.find(p=>p.id===id)).filter(Boolean);
    default: return [];
  }
}
function safePhoto(value) {
  if (typeof value !== 'string') return '';
  if (/^data:image\/jpeg;base64,[A-Za-z0-9+/=]+$/.test(value) && value.length <= 450000) return value;
  try { const u = new URL(value); return u.protocol === 'https:' && !u.username && !u.password ? u.href : ''; } catch { return ''; }
}
const readBannerImage = bannerImages(async id => {
  const snap = await getDoc(doc(db, 'settings', id));
  return safePhoto(snap.data()?.dataUri);
});
function Banner({banner, products, openProduct, navigate, selectCategory}) {
  const [image, setImage] = useState('');
  useEffect(() => {
    let current = true;
    setImage('');
    const src = banner.imageUrl || '';
    if (/^offer-image:offer_image_[a-f0-9-]{36}$/.test(src)) {
      readBannerImage(src.slice('offer-image:'.length)).then(url => { if (current) setImage(url); }).catch(() => {});
    } else setImage(safePhoto(src));
    return ()=>{current=false;};
  },[banner.imageUrl]);
  const linked = (Array.isArray(banner.productIds) ? banner.productIds : []).map(id=>products.find(p=>p.id===id)).filter(Boolean);
  function action() {
    if (banner.action==='PRODUCT' && linked[0]) openProduct(linked[0]);
    else if (banner.action==='PRODUCTS' && linked.length===1) openProduct(linked[0]);
    else if (banner.action==='CATEGORY' && banner.target) selectCategory?.(banner.target);
    else if (banner.action==='REPAIR') navigate('repairs');
    else if (banner.action==='WHATSAPP' && /^\d{10,15}$/.test(banner.target)) window.open('https://wa.me/'+banner.target,'_blank','noopener,noreferrer');
    else if (banner.action==='EXTERNAL' && safePhoto(banner.target).startsWith('https:')) window.open(safePhoto(banner.target),'_blank','noopener,noreferrer');
  }
  return <article className="rounded-xl border border-[#333] overflow-hidden bg-[#141414]">
    {image && <button type="button" className="block w-full" onClick={action}><img src={image} alt={banner.title} className="w-full max-h-64 object-contain" /></button>}
    <div className="p-3"><button type="button" onClick={action} className="text-white font-bold text-left">{banner.title}</button>
    {banner.couponCode && banner.couponPercent>0 && <p className="text-sm text-amber-300">Offer code: {banner.couponCode} · {banner.couponPercent}% off eligible products</p>}
    {banner.action==='PRODUCTS' && linked.length>1 && <div className="flex flex-wrap gap-2 mt-2">{linked.map(p=><button key={p.id} onClick={()=>openProduct(p)} className="outline-gold-btn !text-xs">{p.name}</button>)}</div>}
    </div></article>;
}
export default function HomePage({setActivePage,setSelectedProduct,onSelectProduct,onAddToCart,onBuyNow,onShowToast,onSelectCategory,products=[],shopInfo=DEFAULT_SHOP_INFO}) {
  const info=formatShopInfo(shopInfo);
  const [config,setConfig]=useState({sections:defaults,bestSellerIds:[]});
  const [banners,setBanners]=useState([]);
  const [categories,setCategories]=useState([]);
  const [recent,setRecent]=useState([]);
  const [now,setNow]=useState(Date.now);
  useEffect(()=>{
    const off1=onSnapshot(doc(db,'settings','home_sections'),{includeMetadataChanges:true},s=>{
      if(s.metadata.fromCache||s.metadata.hasPendingWrites)return;
      const d=s.data()||{}, saved=Array.isArray(d.sections)?d.sections.filter(x=>x&&typeof x.id==='string'):[];
      const distinct=[...new Map(saved.map(x=>[x.id,x])).values()];
      setConfig({sections:[...distinct,...defaults.filter(x=>!distinct.some(y=>y.id===x.id))],bestSellerIds:Array.isArray(d.bestSellerIds)?[...new Set(d.bestSellerIds)]:[]});
    },()=>{});
    const off2=onSnapshot(doc(db,'settings','offer_banners'),{includeMetadataChanges:true},s=>{
      if(!s.metadata.fromCache&&!s.metadata.hasPendingWrites)setBanners(Array.isArray(s.data()?.banners)?s.data().banners:[]);
    },()=>{});
    let mounted=true;
    fetchCategoriesFromFirestore({ allowCached: true }).then(r=>{if(mounted&&r.success)setCategories((r.data||[]).filter(c=>c.isActive));}).catch(()=>{});
    const timer=setInterval(()=>setNow(Date.now()),15000);
    return ()=>{mounted=false;off1();off2();clearInterval(timer);};
  },[]);
  const openProduct=p=>{setRecent(old=>[p.id,...old.filter(id=>id!==p.id)].slice(0,50));(onSelectProduct||setSelectedProduct)?.(p);};
  const selectCategory=slug=>{onSelectCategory?.(slug);setActivePage('products');};
  const visibleBanners=banners.filter(b=>b?.active===true&&isActive(b,now)&&(!b.hideWhenOutOfStock||!b.productIds?.length||b.productIds.some(id=>products.some(p=>p.id===id&&available(p))))).sort((a,b)=>(b.priority||0)-(a.priority||0));
  return <div className="container space-y-8 py-6 pb-16">
    <header className="space-y-3"><h1 className="text-2xl sm:text-4xl font-black text-white">{info.shopName}</h1><p className="text-sm text-gray-300">{info.fullAddress}</p><div className="flex flex-wrap gap-3"><button onClick={()=>selectCategory('ALL')} className="gold-btn">Shop accessories</button><button onClick={()=>setActivePage('repairs')} className="outline-gold-btn">Book repair</button><a href={'tel:'+info.dialPhone} className="outline-gold-btn">Contact shop</a></div></header>
    {visibleBanners.length>0 && <section aria-label="Shop offers" className="grid grid-cols-1 md:grid-cols-2 gap-3">{visibleBanners.map(b=><Banner key={b.id} banner={b} products={products} openProduct={openProduct} navigate={setActivePage} selectCategory={selectCategory}/>)}</section>}
    <section><h2 className="text-xl font-bold mb-3">Shop by category</h2><div className="flex flex-wrap gap-2">{categories.filter(c=>! /^(smartphones?|mobile-phones?|old-phones?|repair)$/.test(String(c.slug).toLowerCase())).map(c=><button key={c.id||c.slug} onClick={()=>selectCategory(c.slug)} className="outline-gold-btn !text-xs">{c.name}</button>)}</div></section>
    {config.sections.filter(s=>s.enabled!==false&&isActive(s,now)).map(s=>{
      const list=sectionProducts(s,products,config.bestSellerIds,recent,now).slice(0,Math.max(2,Math.min(12,Number(s.limit)||6)));
      return list.length>0&&<section key={s.id}><h2 className="text-xl font-bold mb-3">{titles[s.kind||s.id]||s.title}</h2><div className="grid-cards">{list.map(p=><ProductCard key={p.id} product={p} onSelect={openProduct} onAddToCart={onAddToCart} onBuyNow={onBuyNow}/>)}</div></section>;
    })}
    <section><h2 className="text-xl font-bold mb-3">Mobile repair</h2><p className="text-sm text-gray-300 mb-3">Contact the shop for a quote based on your phone model and the repair required.</p><button className="outline-gold-btn" onClick={()=>setActivePage('repairs')}>Book repair</button></section>
    <section className="rounded-xl border border-[#333] p-4"><h2 className="font-bold">New & old mobile phones</h2><p className="text-sm text-gray-400">Coming Soon</p></section>
    <AppDownloadSection onShowToast={onShowToast} shopInfo={shopInfo}/>
  </div>;
}
