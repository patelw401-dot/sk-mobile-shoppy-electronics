// Use live catalogue data, never a stock value restored from localStorage.
export function phoneComingSoon(product) {
  const categories = [product?.categorySlug, product?.category]
    .filter(v => typeof v === 'string' && v.trim())
    .map(v => v.toLowerCase().replace(/[^a-z0-9]/g, ''));
  return !categories.length || categories.some(v =>
    /^(new|old|used|secondhand|refurbished|preowned)?(smartphones?|mobilephones?|mobiles?|phones?)$|^preowned$/.test(v)
  );
}

export function cartLimit(product) {
  if (!product || product.active === false || product.isActive === false ||
      product.inStock === false || !Number.isSafeInteger(product.stock) || product.stock <= 0 ||
      !Number.isSafeInteger(product.price) || product.price <= 0 || phoneComingSoon(product)) return 0;
  return Math.min(99, product.stock);
}

export function stockStatus(cart, id, product) {
  const rows = cart.filter(item => item.id === id);
  const limit = cartLimit(product);
  const quantity = rows.reduce((n, item) => n + item.quantity, 0);
  const valid = rows.every(item => Number.isSafeInteger(item.quantity) && item.quantity > 0);
  const problem = !valid ? 'Invalid quantity. Remove this item and add it again.'
    : limit === 0 ? 'Unavailable. Remove this item or check stock again.'
    : quantity > limit ? `Reduce quantity to ${limit} or less.` : '';
  return {quantity, limit, problem, remaining: problem ? 0 : limit - quantity};
}

export function canCheckout(cart, products) {
  return cart.length > 0 && cart.every(({id}) => !stockStatus(cart, id, products.get(id)).problem);
}

export function putProduct(cart, products, id, units = 1, buy = false) {
  const product = products.get(id);
  const reject = error => ({cart, error});
  if (!Number.isSafeInteger(units) || units < 1 || units > 99) return reject('Choose a quantity from 1 to 99.');
  if (product && phoneComingSoon(product)) return reject('Phone sales — Coming Soon');
  const status = stockStatus(cart, id, product);
  if (status.problem) return reject(status.problem);
  if (buy && cart.length && !canCheckout(cart, products)) return reject('Review stock and quantities in your cart.');
  // Buy preserves an existing selection. Only Add and + can increase it.
  if (buy && status.quantity) return {cart};
  if (units > status.remaining) {
    return reject(status.remaining ? `You can add ${status.remaining} more.` : `Maximum ${status.limit} units per order for this product.`);
  }
  const index = cart.findIndex(item => item.id === id);
  if (index >= 0) {
    const next = cart.slice();
    next[index] = {...cart[index], quantity: cart[index].quantity + units};
    return {cart: next};
  }
  const item = {
    id, name: product.name, brand: product.brand || 'SK Mobile',
    category: product.category || product.categorySlug, categorySlug: product.categorySlug,
    price: product.price, originalPrice: product.originalPrice,
    imageUrl: product.imageUrl || product.primaryImage || product.image ||
      (Array.isArray(product.images) && product.images[0]) || '',
    quantity: units, stock: product.stock, inStock: product.inStock
  };
  return {cart: [...cart, item]};
}

export function adjustQuantity(cart, products, id, delta) {
  const index = cart.findIndex(item => item.id === id);
  if (index < 0 || !Number.isSafeInteger(delta) || !delta) return {cart};
  if (delta > 0) return putProduct(cart, products, id, delta);
  // Reductions are permitted even when a product disappeared.
  const next = cart.slice();
  const quantity = cart[index].quantity + delta;
  if (quantity <= 0) next.splice(index, 1);
  else next[index] = {...cart[index], quantity};
  return {cart: next};
}
