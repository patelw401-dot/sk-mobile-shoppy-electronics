// Never read the old unowned sk_mobile_cart key, even on the first login.
export function openCart(uid, storage = () => window.localStorage) {
  const key = uid == null ? null : 'sk_mobile_cart_v2:uid:' + uid;
  let items = [];
  if (key) {
    try {
      const saved = JSON.parse(storage().getItem(key) || '[]');
      if (Array.isArray(saved)) items = saved.filter(i => i && typeof i.id === 'string' &&
        Number.isSafeInteger(i.quantity) && i.quantity > 0 && i.quantity <= 99);
    } catch { /* Unavailable storage must never fall back to another cart. */ }
  }
  return {
    uid, items,
    save(next) {
      this.items = next;
      if (!key) return;
      try {
        if (next.length) storage().setItem(key, JSON.stringify(next));
        else storage().removeItem(key);
      } catch { /* Keep this session usable when storage is unavailable. */ }
    }
  };
}

export function commitForSession(current, expected, items) {
  if (current !== expected) return false;
  current.save(items);
  return true;
}
