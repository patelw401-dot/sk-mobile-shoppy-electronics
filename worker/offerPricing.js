export class OfferChanged extends Error {}
// Prices come from transaction-validated catalog lines, never from the client.
function priceOffer(banners, input, items, subtotal, now) {
  const code = typeof input.couponCode === 'string' ? input.couponCode.trim().toUpperCase() : '';
  if (!code) return { discount: 0, total: subtotal, offerCampaignId: '', couponCode: '' };
  if (!/^[A-Z0-9_-]{3,40}$/.test(code)) throw new Error('Invalid coupon');
  const matches = (Array.isArray(banners) ? banners : []).filter(b =>
    b && b.active === true && b.startsAt <= now && (b.endsAt === 0 || b.endsAt > now) &&
    typeof b.couponCode === 'string' && b.couponCode.toUpperCase() === code &&
    ['PRODUCT','PRODUCTS'].includes(b.action) && Number.isInteger(b.couponPercent) &&
    b.couponPercent > 0 && b.couponPercent <= 90 && Array.isArray(b.productIds));
  if (matches.length !== 1) throw new OfferChanged('Coupon unavailable or expired');
  const b = matches[0];
  const eligible = items.filter(i => b.productIds.includes(i.id)).reduce((sum, i) => sum + i.subtotal, 0);
  const discount = Math.floor(eligible * b.couponPercent / 100);
  const total = subtotal - discount;
  if (!discount || !Number.isSafeInteger(total) || total < 1 || input.offerExpectedTotal !== total) {
    throw new OfferChanged('Coupon total changed or product is not eligible. Refresh checkout.');
  }
  return { discount, total, offerCampaignId: b.id, couponCode: code };
}
export { priceOffer };
