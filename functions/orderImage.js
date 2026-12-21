// Store only compact, complete, catalog-owned image URLs in order snapshots.
// Inline photos stay in the catalog; clients already have product IDs for display.
function compactImageUrl(value) {
 if (typeof value !== "string") return "";
 const src = value.trim();
 if (!src || src.length > 2000 || !/^https?:\/\//i.test(src) || /\s/.test(src)) return "";
 try {
  const url = new URL(src);
  return url.hostname && !url.username && !url.password ? src : "";
 } catch { return ""; }
}

function orderImageUrl(product) {
 for (const candidate of [product.imageUrl, product.primaryImage, product.image,
  Array.isArray(product.images) ? product.images[0] : undefined]) {
  const src = compactImageUrl(candidate);
  if (src) return src;
 }
 return "";
}

module.exports = { compactImageUrl, orderImageUrl };
