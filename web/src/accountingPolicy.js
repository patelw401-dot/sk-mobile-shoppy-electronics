const timestamp = v => v?.toMillis?.() ?? (typeof v === 'string' ? Date.parse(v) : Number(v)) ?? 0;
const gateway = o => !!o.paymentGatewayRef || /Razorpay/i.test(o.paymentMethod || '');
export function verifiedCapture(o) {
  return !o.testMode && !String(o.id || o.orderId || '').startsWith('TEST-RZP-') &&
    !/\(TEST\)/i.test(o.paymentMethod || '') && /^pay_[A-Za-z0-9]+$/.test(o.paymentGatewayRef || '') &&
    o.paymentCollectedBy === 'Razorpay' && timestamp(o.paymentCollectedAt) > 0 &&
    Number.isSafeInteger(o.total) && o.total > 0 && Number.isSafeInteger(o.paidAmountPaise) && o.paidAmountPaise === o.total * 100;
}
export function receivedOrder(o) {
  return !o.testMode && (o.orderStatus || o.status) === 'Delivered' && o.paymentStatus === 'Paid' &&
    timestamp(o.paymentCollectedAt) > 0 && !!o.paymentCollectedBy && Number.isSafeInteger(o.total) && o.total > 0 &&
    (!gateway(o) || (verifiedCapture(o) && !o.refundState));
}
export const cashReceipt = o => !gateway(o) && receivedOrder(o);
export function gatewayTotals(orders, start=0, now=Date.now()) {
  const unique=new Map();
  for(const o of orders) if(verifiedCapture(o)&&timestamp(o.paymentCollectedAt)>=start&&timestamp(o.paymentCollectedAt)<=now&&!unique.has(o.paymentGatewayRef)) unique.set(o.paymentGatewayRef,o);
  const rows=[...unique.values()];
  let capturedPaise=0, refundedPaise=0, unresolvedPaise=0;
  for(const o of rows) {
    capturedPaise+=o.paidAmountPaise;
    if(o.refundState==='processed'&&o.refundAmountPaise===o.paidAmountPaise) refundedPaise+=o.refundAmountPaise;
    else if((o.orderStatus||o.status)==='Cancelled'||o.refundState||o.paymentStatus!=='Paid') unresolvedPaise+=o.paidAmountPaise;
  }
  return {capturedPaise,refundedPaise,unresolvedPaise};
}
