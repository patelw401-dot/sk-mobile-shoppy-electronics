import React, { useState, useMemo, useRef } from 'react';
import ProductReviews from './ProductReviews';
import { stockStatus } from '../cartStock.js';
import FullScreenPhotos from './FullScreenPhotos';
import {RatingLabel} from './ApprovedReviews';
import {validSpecifications,galleryPhotos} from '../productParity';
import { 
  X, 
  Star, 
  ShieldCheck, 
  RotateCcw, 
  Truck, 
  CheckCircle2, 
  ShoppingCart, 
  Zap, 
  Phone, 
  Tag, 
  ChevronRight, 
  Share2, 
  Heart,
  Sliders,
  Sparkles,
  Info,
  Clock,
  Layers,
  Check
} from 'lucide-react';
import { DEFAULT_SHOP_INFO, formatShopInfo } from '../firebase';

export default function ProductDetailsModal({ 
  product, 
  onClose, 
  onAddToCart, 
  onBuyNow, 
  onSelectProduct, 
  allProducts = [],
  cart = [],
  stockPending = false,
  shopInfo = DEFAULT_SHOP_INFO
}) {
  const info = formatShopInfo(shopInfo);
  const [selectedAngle, setSelectedAngle] = useState(0);
  const [quantity, setQuantity] = useState(1);
  const [copiedLink, setCopiedLink] = useState(false);
  const [zoomed, setZoomed] = useState(false);
  const [spin,setSpin]=useState(false),[spinFrame,setSpinFrame]=useState(0);
  const drag=useRef(null),dragged=useRef(false);
  const frames=Array.isArray(product?.spinImages)?product.spinImages.filter(x=>typeof x==='string'&&x.trim()):[];
  const canSpin=frames.length>=12;

  if (!product) return null;

  const numPrice = typeof product.price === 'number' ? product.price : parseFloat(product.price) || 0;
  const numOriginalPrice = typeof product.originalPrice === 'number' ? product.originalPrice : (parseFloat(product.originalPrice) || 0);

  const discountPercent = numOriginalPrice > numPrice && numPrice > 0
    ? Math.round(((numOriginalPrice - numPrice) / numOriginalPrice) * 100)
    : 0;

  const savingsAmount = numOriginalPrice > numPrice && numPrice > 0
    ? numOriginalPrice - numPrice
    : 0;

  const stock = stockStatus(cart, product.id, product);
  const isOutOfStock = stock.limit === 0;
  const maxAdd = Math.min(10, stock.remaining);
  const canAdd = !stockPending && quantity <= maxAdd;
  const canBuy = !stockPending && !stock.problem && (stock.quantity > 0 || canAdd);

  // Specifications resolution: strictly use real non-empty specs from Firestore
  const rawSpecs = product.specifications || product.specs;
  const specEntries = useMemo(()=>validSpecifications(rawSpecs),[rawSpecs]);
  const photos=galleryPhotos(product);
  const galleryViews=photos.map((url,i)=>({label:'Photo '+(i+1),url}));
  const activeImage = spin&&canSpin?frames[spinFrame%frames.length]:(galleryViews[selectedAngle]?.url || galleryViews[0]?.url);

  // Related products from the same category or brand
  const relatedProducts = useMemo(() => {
    if (!allProducts || allProducts.length === 0) return [];
    const pCat = (product.category || '').toLowerCase();
    return allProducts
      .filter(p => p.id !== product.id && (
        (p.category && p.category.toLowerCase() === pCat) ||
        (p.brand && p.brand.toLowerCase() === (product.brand || '').toLowerCase())
      ))
      .slice(0, 4);
  }, [allProducts, product]);

  const handleShare = () => {
    if (navigator.share) {
      navigator.share({
        title: product.name,
        text: `Check out ${product.name} at SK Mobile Shoppy and Electronics Udgir!`,
        url: window.location.href
      }).catch(() => {});
    } else {
      navigator.clipboard?.writeText(window.location.href);
      setCopiedLink(true);
      setTimeout(() => setCopiedLink(false), 2500);
    }
  };

  // Determine Product Quality Badge
  const getQualityBadge = () => {
    if (product.conditionGrade) {
      return {
        label: product.conditionGrade,
        sub: 'Tested with 32-point checklist',
        color: 'bg-amber-500/15 text-amber-300 border-amber-500/30'
      };
    }
    if (product.isPreOwned) {
      return {
        label: 'SK Certified Pre-Owned',
        sub: 'Tested & Sanitized with Shop Warranty',
        color: 'bg-amber-500/15 text-amber-300 border-amber-500/30'
      };
    }
    if (product.showOriginalBadge !== true) return null;
    return {
      label: '100% Original Brand New',
      sub: 'Factory Sealed with Official Billing',
      color: 'bg-[#D4AF37]/15 text-[#D4AF37] border-[#D4AF37]/30'
    };
  };

  const qualityBadge = getQualityBadge();

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-3 sm:p-5 bg-black/85 backdrop-blur-md animate-in fade-in overflow-y-auto">
      {zoomed && activeImage && <FullScreenPhotos photos={photos} index={Math.min(selectedAngle,photos.length-1)} onIndex={setSelectedAngle} onClose={()=>setZoomed(false)} name={product.name}/>} 
      <div className="relative w-full max-w-4xl bg-[#111111] border border-[#D4AF37]/40 rounded-2xl sm:rounded-3xl shadow-2xl overflow-hidden my-auto max-h-[92dvh] flex flex-col text-white">
        
        {/* Top Header / Bar */}
        <div className="px-5 py-3.5 bg-[#161616] border-b border-[#242424] flex items-center justify-between shrink-0">
          <div className="flex items-center gap-2 text-xs">
            <span className="font-extrabold text-[#D4AF37] tracking-wider uppercase">
              SK Mobile Udgir
            </span>
            <span className="text-gray-600">•</span>
            <span className="text-gray-400 capitalize truncate max-w-[150px] sm:max-w-none">
              {product.category || 'Product Details'}
            </span>
            <span className="text-gray-600">•</span>
            <span className="text-gray-300 font-medium truncate max-w-[120px] sm:max-w-[200px]">
              {product.brand}
            </span>
          </div>

          <div className="flex items-center gap-2">
            <button
              onClick={handleShare}
              className="p-1.5 rounded-lg bg-[#222222] text-gray-300 hover:text-white hover:bg-[#2C2C2C] transition"
              title="Share Product"
            >
              <Share2 size={16} />
            </button>
            <button
              onClick={onClose}
              className="p-1.5 rounded-lg bg-[#222222] text-gray-400 hover:text-white hover:bg-red-950/40 hover:border hover:border-red-500/40 transition"
              title="Close (Esc)"
            >
              <X size={18} />
            </button>
          </div>
        </div>

        {/* Scrollable Body */}
        <div className="overflow-y-auto p-5 sm:p-7 space-y-7 flex-1">
          {/* Main Grid: Left Gallery + Right Key Details */}
          <div className="grid grid-cols-1 md:grid-cols-12 gap-6 sm:gap-8 items-start">
            
            {/* LEFT: 1. Product Images Gallery (5 cols) */}
            <div className="md:col-span-5 space-y-3">
              {/* Main Image Box */}
              <div className="relative aspect-square rounded-2xl bg-gradient-to-b from-[#1C1C1C] to-[#121212] border border-[#2B2B2B] p-4 flex items-center justify-center overflow-hidden group shadow-inner">
                {activeImage ? (
                  <img
                    src={activeImage}
                    alt={product.name}
                    draggable={false} onPointerDown={e=>{drag.current={start:e.clientX,last:e.clientX};dragged.current=false;try{e.currentTarget.setPointerCapture(e.pointerId);}catch{}}} onPointerMove={e=>{if(!drag.current)return;const delta=e.clientX-drag.current.last;if(spin&&canSpin&&Math.abs(delta)>=12){const steps=Math.trunc(delta/12);setSpinFrame(i=>((i-steps)%frames.length+frames.length)%frames.length);drag.current.last+=steps*12;dragged.current=true;}}} onPointerUp={e=>{if(drag.current&&!spin){const dx=e.clientX-drag.current.start;if(Math.abs(dx)>36){dragged.current=true;setSelectedAngle(i=>Math.max(0,Math.min(photos.length-1,i+(dx<0?1:-1))));}}drag.current=null;}} onPointerCancel={()=>{drag.current=null;dragged.current=true;}} style={{touchAction:'pan-y'}} onClick={()=>{if(!spin&&!dragged.current)setZoomed(true);}} role="button" tabIndex={0} onKeyDown={e=>{if(e.key==='Enter'||e.key===' '){e.preventDefault();if(!spin)setZoomed(true);}}}
                    className="w-full h-full object-contain cursor-zoom-in transition-transform duration-300 group-hover:scale-105"
                    onError={(e) => {
                      e.currentTarget.style.display = 'none';
                      if (e.currentTarget.nextElementSibling) {
                        e.currentTarget.nextElementSibling.style.display = 'flex';
                      }
                    }}
                  />
                ) : null}

                {/* Fallback Icon */}
                <div 
                  style={{ display: activeImage ? 'none' : 'flex' }}
                  className="flex-col items-center justify-center text-center p-6"
                >
                  <div className="w-20 h-20 rounded-2xl bg-[#222222] flex items-center justify-center text-[#D4AF37] mb-3 border border-[#333333]">
                    <Tag size={36} />
                  </div>
                  <span className="text-xs font-bold text-gray-400 uppercase tracking-widest">
                    {product.brand}
                  </span>
                </div>

                {/* Badges on Image */}
                <div className="absolute top-3 left-3 flex flex-col gap-1.5">
                  {(product.showOriginalBadge === true || (product.badge && !/original|brand new/i.test(product.badge))) && (
                    <span className="text-[10px] uppercase font-bold tracking-wider px-2.5 py-1 rounded-md bg-[#D4AF37] text-black shadow-md">
                      {product.showOriginalBadge === true ? '100% Original Brand New' : product.badge}
                    </span>
                  )}
                  {discountPercent > 0 && (
                    <span className="text-[10px] font-extrabold px-2 py-0.5 rounded-md bg-emerald-500 text-white shadow-md">
                      {discountPercent}% OFF
                    </span>
                  )}
                </div>

                {/* Live Stock Overlay */}
                <div className="absolute bottom-3 left-3 right-3">
                  {isOutOfStock ? (
                    <div className="py-1 px-2.5 rounded-lg bg-red-950/80 border border-red-800/80 text-[11px] font-bold text-red-300 flex items-center justify-center gap-1.5 backdrop-blur-sm">
                      <span className="w-2 h-2 rounded-full bg-red-500"></span>
                      <span>Out of Stock • Restock In Progress</span>
                    </div>
                  ) : (
                    <div className="py-1 px-2.5 rounded-lg bg-[#0A0A0A]/85 border border-[#262626] text-[11px] font-semibold text-emerald-400 flex items-center justify-center gap-1.5 backdrop-blur-sm">
                      <span className="w-2 h-2 rounded-full bg-emerald-400 animate-pulse"></span>
                      <span>In Stock • Ready for Pickup at Udgir Store</span>
                    </div>
                  )}
                </div>
              </div>

              <div className="flex flex-wrap gap-2 py-2">{photos.length>0&&<button type="button" className="outline-gold-btn" onClick={()=>{setSpin(false);setZoomed(true);}}>View full screen</button>}{canSpin&&<button type="button" className="outline-gold-btn" onClick={()=>setSpin(v=>!v)}>{spin?'360° ON · Swipe to rotate':'View product in 360°'}</button>}</div>
              {/* Gallery Angles Thumbnails */}
              <div className="grid grid-cols-4 gap-2">
                {galleryViews.map((view, idx) => (
                  <button
                    key={idx}
                    type="button"
                    onClick={() => {setSelectedAngle(idx);setSpin(false);}}
                    className={`p-1.5 rounded-xl border text-center transition-all ${
                      selectedAngle === idx
                        ? 'border-[#D4AF37] bg-[#D4AF37]/15 ring-1 ring-[#D4AF37]'
                        : 'border-[#262626] bg-[#161616] hover:border-gray-500'
                    }`}
                  >
                    <div className="w-full h-10 rounded-lg bg-[#202020] flex items-center justify-center overflow-hidden mb-1">
                      {view.url ? (
                        <img 
                          src={view.url}
                          alt={view.label}
                          className="w-full h-full object-contain p-0.5" 
                        />
                      ) : (
                        <Tag size={14} className="text-gray-500" />
                      )}
                    </div>
                    <span className="text-[9px] font-medium text-gray-300 truncate block">
                      {view.label}
                    </span>
                  </button>
                ))}
              </div>
            </div>

            {/* RIGHT: Name, Brand, Price, Rating, Quality (7 cols) */}
            <div className="md:col-span-7 space-y-4">
              
              {/* Brand & Category Breadcrumbs */}
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-2">
                  <span className="text-xs uppercase font-extrabold px-2.5 py-0.5 rounded-md bg-[#D4AF37]/20 text-[#D4AF37] border border-[#D4AF37]/40 tracking-wider">
                    {product.brand}
                  </span>
                  <span className="text-xs text-gray-400 capitalize">
                    Category: <strong className="text-gray-200">{product.category || 'General'}</strong>
                  </span>
                </div>

                {/* 11. Customer Rating */}
                <div className="flex items-center gap-1.5 bg-[#1C1C1C] px-2.5 py-1 rounded-lg border border-[#2D2D2D] text-xs">
                  <div className="flex items-center text-amber-400">
                    <Star size={14} className="fill-amber-400 text-amber-400" />
                    <span className="ml-1 font-extrabold text-white"><RatingLabel productId={product.id}/></span>
                  </div>
                  <span className="text-gray-500 text-[11px]">
                    
                  </span>
                </div>
              </div>

              {/* 2. Product Name */}
              <h1 className="text-xl sm:text-2xl font-black text-white leading-snug tracking-tight">
                {product.name}
              </h1>

              {/* 5. Product Quality / Condition Grade */}
              {qualityBadge && <div className={`p-3 rounded-xl border flex items-center justify-between gap-3 ${qualityBadge.color}`}>
                <div className="flex items-center gap-2.5">
                  <ShieldCheck size={20} className="shrink-0" />
                  <div>
                    <div className="text-xs font-bold leading-tight">{qualityBadge.label}</div>
                    <div className="text-[10px] opacity-80">{qualityBadge.sub}</div>
                  </div>
                </div>
                <span className="text-[10px] uppercase font-bold tracking-wider px-2 py-0.5 rounded bg-black/40">
                  SK Verified
                </span>
              </div>}

              {/* 4. Price / MRP / Discount */}
              <div className="p-4 rounded-xl bg-[#151515] border border-[#242424] space-y-2">
                <div className="flex items-baseline gap-3 flex-wrap">
                  <span className="text-3xl font-black text-[#D4AF37] tracking-tight">
                    ₹{numPrice.toLocaleString('en-IN')}
                  </span>

                  {numOriginalPrice > numPrice && (
                    <>
                      <span className="text-sm text-gray-500 line-through">
                        MRP ₹{numOriginalPrice.toLocaleString('en-IN')}
                      </span>
                      <span className="text-xs font-extrabold px-2 py-0.5 rounded bg-emerald-500/20 text-emerald-400 border border-emerald-500/30">
                        Save {discountPercent}%
                      </span>
                    </>
                  )}
                </div>

                {savingsAmount > 0 && (
                  <p className="text-xs text-emerald-400 font-semibold">
                    ✓ You save ₹{savingsAmount.toLocaleString('en-IN')} with store special pricing
                  </p>
                )}

                <div className="text-[11px] text-gray-400 flex items-center gap-2 pt-1 border-t border-[#222222]">
                  <span>Inclusive of all taxes</span>
                  <span>•</span>
                  <span>GST Invoice Available</span>
                  <span>•</span>
                  <span>Store Pickup / Same-Day Udgir Delivery</span>
                </div>
              </div>

              {/* 6. Product Description */}
              {product.description && (
                <div className="space-y-1">
                  <h4 className="text-xs font-bold uppercase tracking-wider text-gray-400">
                    Product Overview
                  </h4>
                  <p className="text-xs sm:text-sm text-gray-300 leading-relaxed bg-[#141414] p-3 rounded-xl border border-[#222222]">
                    {product.description}
                  </p>
                </div>
              )}

              {stock.quantity > 0 && !isOutOfStock && (
                <p role="status" className="text-xs text-amber-300">
                  {stock.problem || `${stock.quantity} in cart. Buy uses that quantity. You can add ${stock.remaining} more.`}
                </p>
              )}
              {!isOutOfStock && maxAdd > 0 && quantity > maxAdd && (
                <p role="status" className="text-xs text-amber-300">Reduce quantity to {maxAdd} or less.</p>
              )}
              {/* 14 & 15. Action Buttons (Quantity, Add to Cart, Buy Now) */}
              <div className="pt-2 space-y-3">
                {!isOutOfStock ? (
                  <div className="flex flex-col sm:flex-row items-stretch sm:items-center gap-3">
                    {/* Quantity Selector */}
                    <div className="flex items-center justify-between border border-[#333333] rounded-xl bg-[#161616] px-3 py-2 w-full sm:w-32">
                      <span className="text-xs text-gray-400 font-medium">Qty:</span>
                      <div className="flex items-center gap-3">
                        <button
                          type="button"
                          onClick={() => setQuantity(q => Math.max(1, q - 1))}
                          className="w-6 h-6 rounded bg-[#242424] text-white hover:bg-[#333333] flex items-center justify-center font-bold text-xs"
                        >
                          -
                        </button>
                        <span className="font-extrabold text-sm text-white w-4 text-center">
                          {quantity}
                        </span>
                        <button
                          type="button"
                          disabled={stockPending || quantity >= maxAdd}
                          onClick={() => setQuantity(q => Math.min(maxAdd, q + 1))}
                          className="disabled:opacity-40 disabled:cursor-not-allowed w-6 h-6 rounded bg-[#242424] text-white hover:bg-[#333333] flex items-center justify-center font-bold text-xs"
                        >
                          +
                        </button>
                      </div>
                    </div>

                    {/* Add to Cart */}
                    <button
                      type="button"
                      disabled={!canAdd}
                      onClick={() => {
                        onAddToCart?.(product, quantity);
                        onClose?.();
                      }}
                      className="disabled:opacity-40 flex-1 py-3 px-4 rounded-xl text-xs sm:text-sm font-bold bg-[#1C1C1C] hover:bg-[#282828] text-white border border-[#3A3A3A] hover:border-[#D4AF37] transition flex items-center justify-center gap-2 shadow-md"
                    >
                      <ShoppingCart size={16} className="text-[#D4AF37]" />
                      <span>Add to Cart</span>
                    </button>

                    {/* Buy Now */}
                    <button
                      type="button"
                      disabled={!canBuy}
                      onClick={() => {
                        onBuyNow ? onBuyNow(product, quantity) : onAddToCart?.(product, quantity);
                        onClose?.();
                      }}
                      className="disabled:opacity-40 flex-1 gold-btn !text-xs sm:!text-sm !py-3 flex items-center justify-center gap-2 font-bold shadow-lg shadow-[#D4AF37]/20"
                    >
                      <Zap size={16} />
                      <span>Buy Now</span>
                    </button>
                  </div>
                ) : (
                  <div className="p-3.5 rounded-xl bg-[#181818] border border-red-900/40 text-center space-y-2">
                    <p className="text-xs font-bold text-red-400">
                      Currently Out of Stock at Udgir Store
                    </p>
                    <a
                      href={`tel:${info.dialPhone}`}
                      className="inline-flex items-center justify-center gap-2 py-2 px-4 rounded-lg bg-[#222222] hover:bg-[#2C2C2C] text-xs font-semibold text-[#D4AF37] transition"
                    >
                      <Phone size={14} />
                      <span>Call {info.phoneNumber} to Pre-Order / Inquire Restock</span>
                    </a>
                  </div>
                )}
              </div>
            </div>
          </div>

          {/* 8. Product Specifications (shown only when real entries exist from Firestore) */}
          {specEntries.length > 0 && (
            <div className="p-5 rounded-2xl bg-[#141414] border border-[#242424] space-y-3">
              <div className="flex items-center justify-between border-b border-[#242424] pb-3">
                <div className="flex items-center gap-2">
                  <Sliders size={18} className="text-[#D4AF37]" />
                  <h3 className="text-sm sm:text-base font-bold text-white">
                    Technical Specifications
                  </h3>
                </div>
                <span className="text-[10px] text-gray-500 font-semibold uppercase tracking-wider">
                  Category: {product.category || 'General'}
                </span>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2 text-xs">
                {specEntries.map(([key, value]) => (
                  <div 
                    key={key} 
                    className="flex items-center justify-between p-2.5 rounded-lg bg-[#181818] border border-[#222222] hover:border-[#333333] transition"
                  >
                    <span className="text-gray-400 font-medium">{key}</span>
                    <span className="text-gray-200 font-bold text-right max-w-[60%] truncate">
                      {typeof value === 'object' ? JSON.stringify(value) : String(value)}
                    </span>
                  </div>
                ))}
              </div>
            </div>
          )}

          {/* 9 & 10. Warranty & Return Policy Grid */}
          {(product.hasWarranty || (product.hasReturnPolicy !== undefined ? Boolean(product.hasReturnPolicy) : true)) && (
            <div className={`grid grid-cols-1 ${(product.hasWarranty && (product.hasReturnPolicy !== undefined ? Boolean(product.hasReturnPolicy) : true)) ? 'sm:grid-cols-2' : ''} gap-4`}>
              
              {/* 9. Warranty Section */}
              {product.hasWarranty && (
                <div className="p-4 rounded-xl bg-[#D4AF37]/10 border border-[#D4AF37]/30 space-y-2">
                  <div className="flex items-center gap-2 text-[#D4AF37] font-bold text-sm">
                    <ShieldCheck size={18} />
                    <span>
                      {product.warrantyDuration
                        ? `${product.warrantyDuration} Store / Brand Warranty`
                        : (typeof product.warranty === 'string' && product.warranty.trim()
                            ? product.warranty 
                            : '1 Year Store & Brand Warranty')}
                    </span>
                  </div>
                  <p className="text-xs text-gray-300 leading-relaxed">
                    {product.warrantyDescription || 
                     `100% genuine guaranteed with repair and replacement assistance at ${info.shopName}, ${info.fullAddress}.`}
                  </p>
                </div>
              )}

              {/* 10. Return / Refund Policy */}
              {(product.hasReturnPolicy !== undefined ? Boolean(product.hasReturnPolicy) : true) && (
                <div className="p-4 rounded-xl bg-[#141414] border border-[#262626] space-y-2">
                  <div className="flex items-center gap-2 text-emerald-400 font-bold text-sm">
                    <RotateCcw size={18} />
                    <span>{product.returnTitle || '7-Day Return'}</span>
                  </div>
                  <p className="text-xs text-gray-300 leading-relaxed">
                    {product.returnDescription || 'Hassle-free replacement at Udgir counter'}
                  </p>
                </div>
              )}
            </div>
          )}

          <ProductReviews key={product.id} product={product} />
          {/* 16. Related Products */}
          {relatedProducts.length > 0 && (
            <div className="space-y-3 pt-2">
              <div className="flex items-center justify-between">
                <h3 className="text-sm sm:text-base font-bold text-white flex items-center gap-2">
                  <Sparkles size={16} className="text-[#D4AF37]" />
                  <span>Related Products in {product.category || 'Store'}</span>
                </h3>
                <span className="text-xs text-gray-500">Tap to view</span>
              </div>

              <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
                {relatedProducts.map((rel) => {
                  const relPrice = typeof rel.price === 'number' ? rel.price : (parseFloat(rel.price) || 0);
                  return (
                    <div
                      key={rel.id || Math.random()}
                      onClick={() => {
                        onSelectProduct?.(rel);
                      }}
                      className="p-3 rounded-xl bg-[#141414] border border-[#242424] hover:border-[#D4AF37] cursor-pointer transition flex flex-col justify-between group"
                    >
                      <div className="h-24 rounded-lg bg-[#1C1C1C] flex items-center justify-center p-2 mb-2 overflow-hidden">
                        {rel.imageUrl || rel.image ? (
                          <img 
                            src={rel.imageUrl || rel.image} 
                            alt={rel.name || 'Related Product'} 
                            className="w-full h-full object-contain group-hover:scale-105 transition"
                          />
                        ) : (
                          <Tag size={20} className="text-[#D4AF37]" />
                        )}
                      </div>
                      <div className="text-[10px] uppercase font-bold text-gray-500 truncate">{rel.brand || 'SK Mobile'}</div>
                      <h4 className="text-xs font-bold text-white group-hover:text-[#D4AF37] transition line-clamp-1 mb-1">
                        {rel.name || 'Store Item'}
                      </h4>
                      <div className="text-xs font-black text-[#D4AF37]">
                        ₹{relPrice.toLocaleString('en-IN')}
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>
          )}

          {/* Store Footer Telemetry in Modal */}
          <div className="p-4 rounded-xl bg-[#0F0F0F] border border-[#222222] flex flex-wrap items-center justify-between gap-3 text-xs text-gray-400">
            <div className="flex items-center gap-2">
              <Truck size={15} className="text-[#D4AF37]" />
              <span>{info.shopName} • {info.fullAddress}</span>
            </div>
            <a
              href={`tel:${info.dialPhone}`}
              className="text-[#D4AF37] hover:underline font-bold flex items-center gap-1"
            >
              <Phone size={13} />
              <span>Call Helpline: {info.phoneNumber}</span>
            </a>
          </div>
        </div>

      </div>
    </div>
  );
}