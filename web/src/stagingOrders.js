import { checkDeliveryConflict } from './deliveryQuote.js';
const stagingWorker = 'https://sk-mobile-shoppy-electronics.patelw401.workers.dev';

export function stagingConfig(env) {
  if (!env.VITE_STAGING_ORDER_API) {
    if (env.STAGING_BRANCH_PREVIEW) throw new Error('Staging preview requires its Worker configuration.');
    return null;
  }
  if (env.VITE_STAGING_ORDER_API.replace(/\/$/, '') !== stagingWorker) {
    throw new Error('Unexpected staging Worker URL.');
  }
  if (!env.VITE_STAGING_FIREBASE_API_KEY || !env.VITE_STAGING_FIREBASE_APP_ID) {
    throw new Error('Staging requires the Firebase web app configuration.');
  }
  return {
    apiKey: env.VITE_STAGING_FIREBASE_API_KEY,
    appId: env.VITE_STAGING_FIREBASE_APP_ID,
    projectId: 'sk-mobile-staging',
    authDomain: 'sk-mobile-staging.firebaseapp.com',
    storageBucket: env.VITE_STAGING_FIREBASE_STORAGE_BUCKET,
    messagingSenderId: env.VITE_STAGING_FIREBASE_MESSAGING_SENDER_ID
  };
}

export async function sendStagingOrder(name, payload, auth, send = fetch) {
  const routes = { createStoreOrder: '/orders', createOfferOrder: '/orders/offer', cancelStoreOrder: '/orders/cancel', customerCodStatus: '/orders/cod-status', updateStoreOrderStatus: '/orders/status', createRepair: '/repairs', updateRepairStatus: '/repairs/status' };
  if (!Object.hasOwn(routes, name)) throw new Error('Unknown order operation.');
  if (auth.app.options.projectId !== 'sk-mobile-staging') throw new Error('Staging authentication required.');
  const user = auth.currentUser;
  if (!user) throw new Error('Sign in first.');
  const response = await send(stagingWorker + routes[name], {
    method: 'POST', redirect: 'error',
    headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + await user.getIdToken() },
    body: JSON.stringify(payload)
  });
  if (response.status === 409) checkDeliveryConflict(409, await response.json().catch(() => null));
  if (!response.ok && name === 'updateStoreOrderStatus') {
    const detail = await response.json().catch(() => null);
    throw new Error(detail?.error || `Status update failed (HTTP ${response.status}).`);
  }
  if (!response.ok) throw new Error(response.status === 503 ? 'Staging checkout is unavailable.' : 'Order request was rejected.');
  const result = await response.json();
  if (!result?.data) throw new Error('Missing order confirmation.');
  return result;
}
