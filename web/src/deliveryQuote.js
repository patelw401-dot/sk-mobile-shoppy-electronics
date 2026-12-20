export function deliveryItems(cart) {
  return cart.map(({id, quantity, selectedColor, price}) => ({
    id, quantity, color: selectedColor || '', expectedPrice: price
  }));
}

export function deliveryQuote(cart, total, coupon) {
  return {lines: JSON.stringify(deliveryItems(cart)), total, coupon};
}

// An intentional coupon edit is reflected in the button total. A live change to
// a previously visible price (including two offsetting changes) needs review.
export function priceReviewRequired(previous, current) {
  return previous.lines !== current.lines ||
    (previous.coupon === current.coupon && previous.total !== current.total);
}

export function deliveryAttemptKey(uid, payload) {
  // A lost response must not create another order just because prices refreshed.
  const {total, offerExpectedTotal, items, ...details} = payload;
  return JSON.stringify([uid, details, items.map(i => [i.id, i.quantity, i.selectedColor || ''])]);
}

export function checkDeliveryConflict(status, body) {
  if (status === 409 && body?.code === 'CHECKOUT_CHANGED') {
    const error = new Error('Prices or offers changed. No order was placed. Review the latest total.');
    error.code = 'CHECKOUT_CHANGED';
    throw error;
  }
}
