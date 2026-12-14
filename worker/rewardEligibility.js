// Unpublished candidate. No HTTP route imports this module.
// The caller must authenticate using verifyFirebaseToken, not request JSON.
// Keep purchase-based guaranteed rewards separate from free-entry chance prizes.
import { fields, unpack } from './firestore.js';

export const CAMPAIGN_ID = 'sk-new-year-2027';
const validId = value => typeof value === 'string' && /^[A-Za-z0-9_-]{1,128}$/.test(value);
const int = Number.isSafeInteger;

export function validRewardThresholds(values) {
  return Array.isArray(values) && values.length === 4 &&
    values.every((v, i) => int(v) && v >= 1 && v <= 10000000 && (i === 0 || v > values[i-1]));
}

function validSchedule(config, now) {
  return int(now) && int(config?.startsAt) && int(config?.endsAt) &&
    config.startsAt > 0 && config.endsAt > config.startsAt &&
    now >= config.startsAt && now < config.endsAt;
}

// Only for deterministic guaranteed rewards, never for spin entry.
// Inputs must be authoritative order and independently verified settlement records.
// COD with Pending payment is intentionally ineligible until cash is recorded reliably.
export function guaranteedPurchaseLevels({ uid, order, settlement, config, now }) {
  if (!validId(uid) || !validSchedule(config, now) || config.mode !== 'GUARANTEED_PURCHASE' ||
      config.active !== true || !validRewardThresholds(config.thresholds)) return [];
  if (!order || !validId(order.orderId) || order.customerId !== uid ||
      order.id !== order.orderId || order.status !== 'Delivered' || order.orderStatus !== 'Delivered' ||
      order.paymentStatus !== 'Paid' || order.stockDeducted !== true || order.stockTracking !== true ||
      order.testMode === true || order.refundState || order.refundStatus ||
      order.returnStatus || order.cancellationReason || !int(order.createdAt) ||
      order.createdAt < config.startsAt || order.createdAt >= config.endsAt) return [];
  if (!int(order.subtotal) || !int(order.discount) || order.discount < 0 ||
      !int(order.total) || order.total < 1 || order.total !== order.subtotal - order.discount ||
      order.total > Math.floor(Number.MAX_SAFE_INTEGER / 100)) return [];
  if (!settlement || settlement.orderId !== order.orderId || settlement.customerId !== uid ||
      settlement.verified !== true || settlement.testMode !== false ||
      settlement.status !== 'FINAL_PAID' || settlement.refundedPaise !== 0 ||
      settlement.paidAmountPaise !== order.total * 100) return [];
  return config.thresholds.flatMap((amount, index) => order.total >= amount ? [index + 1] : []);
}

function checkFreeConfig(config, now) {
  if (config.id !== CAMPAIGN_ID || config.active !== true ||
      config.mode !== 'FREE_ENTRY' || config.releaseApproved !== true ||
      !validSchedule(config, now) || !validId(config.termsVersion)) {
    throw new Error('Free-entry promotion unavailable');
  }
}

// Returns a stable claim key, not a prize. A repeat cannot create another claim.
// This candidate is deliberately not exposed: prize allocation and stock must be
// integrated into the same transaction before any real entry can be accepted.
export async function reserveFreeSpinClaimDraft(db, verifiedClaims, input, now = Date.now()) {
  const uid = verifiedClaims?.sub;
  if (!validId(uid) || verifiedClaims?.firebase?.sign_in_provider === 'anonymous' ||
      !int(input?.wheel) || input.wheel < 1 || input.wheel > 4 ||
      Object.keys(input).some(k => k !== 'wheel')) throw new Error('Invalid entry');
  const wheel = input.wheel;
  const claimId = CAMPAIGN_ID + '_' + uid + '_' + wheel;
  return db.transaction(async get => {
    const previous = await get('spinClaims', claimId);
    if (previous) {
      const record = unpack(previous);
      if (record.customerId !== uid || record.campaignId !== CAMPAIGN_ID || record.wheel !== wheel ||
          record.entryType !== 'FREE_ENTRY' || record.status !== 'PENDING_ALLOCATION')
        throw new Error('Claim conflict');
      return { writes: [], result: { claimId, status: record.status, replay: true } };
    }
    const config = unpack(await get('offerSpinConfigs', CAMPAIGN_ID));
    checkFreeConfig(config, now);
    // A server-issued free-entry entitlement is required. No purchase/order IDs,
    // cart totals, arbitrary request IDs, or client-provided terms are accepted.
    const entry = unpack(await get('spinFreeEntries', claimId));
    if (entry.customerId !== uid || entry.campaignId !== CAMPAIGN_ID || entry.wheel !== wheel ||
        entry.entryType !== 'FREE_ENTRY' || entry.approved !== true ||
        entry.termsVersion !== config.termsVersion || !int(entry.expiresAt) || entry.expiresAt <= now)
      throw new Error('Free entry unavailable');
    const record = { claimId, campaignId: CAMPAIGN_ID, customerId: uid, wheel,
      entryType: 'FREE_ENTRY', status: 'PENDING_ALLOCATION', termsVersion: config.termsVersion, createdAt: now };
    return {
      writes: [{ update: { name: db.name('spinClaims', claimId), fields: fields(record) },
        currentDocument: { exists: false } }],
      result: { claimId, status: record.status, replay: false }
    };
  });
}
