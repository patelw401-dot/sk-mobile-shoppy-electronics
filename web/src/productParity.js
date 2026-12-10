// Shared product-detail presentation rules ported from Android ProductDetailScreen.
export function validSpecifications(raw) {
 const rows=Object.entries(raw&&typeof raw==='object'&&!Array.isArray(raw)?raw:{}).filter(([k,v])=>k.trim()&&typeof v==='string'&&v.trim());
 const keys=new Set(['port type','input','charging power','output','compatibility','fast charging','cable included']);
 if(rows.filter(([k])=>keys.has(k.trim().toLowerCase())).length>=5&&rows.some(([,v])=>/GaN III|65W Max Power Delivery/i.test(v)))return [];
 return rows.filter(([,v])=>!/rapid super fast charge|high-efficiency multi-core chipset|5g dual sim|latest android with official updates|ultra-clear high-resolution sensor|120hz fluid amoled/i.test(v));
}
export function approvedRating(rows){
 const ratings=rows.filter(r=>r.isApproved===true&&Number.isInteger(r.rating)&&r.rating>=1&&r.rating<=5);
 return {count:ratings.length,average:ratings.length?ratings.reduce((sum,r)=>sum+r.rating,0)/ratings.length:null};
}
export function galleryPhotos(product){
 return [...new Set([...(Array.isArray(product.images)?product.images:[]),product.primaryImage||product.imageUrl||product.image].filter(v=>typeof v==='string'&&v.trim()).map(v=>v.trim()))];
}
