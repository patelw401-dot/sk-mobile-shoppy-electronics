// Resolve from the order snapshot first, then from the already-loaded catalog.
// Never issue a Firestore read merely to display an order thumbnail.
function usablePhoto(value) {
 if (typeof value !== 'string') return '';
 const src=value.trim();
 if (/^data:/i.test(src)) {
  const comma=src.indexOf(',');
  if(comma<0 || !/^data:image\/[\w.+-]+;base64$/i.test(src.slice(0,comma))) return '';
  const payload=src.slice(comma+1);
  // Legacy online orders sliced inline images at exactly 2,000 characters.
  if(src.length===2000 || !payload.length || payload.length%4!==0 || !/^[A-Za-z0-9+/]+={0,2}$/.test(payload)) return '';
  return src;
 }
 if (!/^https?:\/\//i.test(src)) return '';
 try { const url=new URL(src); return url.hostname&&!url.username&&!url.password?src:''; } catch { return ''; }
}

function cover(product) {
 for(const candidate of [product?.imageUrl,product?.primaryImage,product?.image,Array.isArray(product?.images)?product.images[0]:null]) {
  const src=usablePhoto(candidate);
  if(src) return src;
 }
 return '';
}

export function resolveOrderItemImage(item,products=[]) {
 const direct=cover(item);
 if(direct) return direct;
 if(!Array.isArray(products)) return '';
 const id=typeof item?.id==='string'?item.id.trim():'';
 if(id && id!=='PROD-GEN') return cover(products.find(p=>p?.id===id));
 // Only older snapshots without product IDs use a unique name match.
 const name=typeof item?.name==='string'?item.name.trim().toLowerCase():'';
 if(!name) return '';
 const matches=products.filter(p=>typeof p?.name==='string'&&p.name.trim().toLowerCase()===name);
 return matches.length===1?cover(matches[0]):'';
}
