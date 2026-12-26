import {deliveryAttemptKey} from './deliveryQuote.js';

// Retain only a digest and the server's idempotency key, never checkout details.
export async function reserveDelivery(uid, payload, storage = window.localStorage, locks = globalThis.navigator?.locks) {
  const data = new TextEncoder().encode(deliveryAttemptKey(uid, payload));
  const hash = new Uint8Array(await crypto.subtle.digest('SHA-256', data));
  const key = 'sk_cod_v1:' + Array.from(hash, n => n.toString(16).padStart(2,'0')).join('');
  const reserve = () => {
    const existing = storage.getItem(key);
    const id = existing ?? 'SKM-ORD-' + crypto.randomUUID();
    if (!/^SKM-ORD-[0-9a-f-]{36}$/.test(id)) throw Error('Invalid saved attempt. Check My Orders.');
    if (!existing) storage.setItem(key, id);
    if (storage.getItem(key) !== id) throw Error('Cannot save attempt. Check My Orders.');
    return {id, finish() {
      try { if (storage.getItem(key) === id) storage.removeItem(key); }
      catch { /* Keep a safe retry ID if storage becomes unavailable. */ }
    }};
  };
  return locks ? locks.request(key, reserve) : reserve();
}

export function blockNewOrder({unavailable, submitting, paymentPending, confirmed}) {
  return unavailable && !submitting && !paymentPending && !confirmed;
}
