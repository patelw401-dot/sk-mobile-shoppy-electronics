export function canPayAtDelivery(storeEnabled, uid, result) {
  return storeEnabled === true && !!uid && result?.uid === uid && result.allowed === true;
}

export function isPayOnDelivery(order) {
  return ['Cash on Delivery', 'Cash on Delivery (COD)', 'COD', 'UPI / QR Code on Delivery'].includes(order?.paymentMethod)
    && (!order.paymentGatewayRef || String(order.paymentGatewayRef).startsWith('COD-'));
}
