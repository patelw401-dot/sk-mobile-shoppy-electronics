// Older clients omitted the method for standard delivery. Never infer pickup.
function allowedDelivery(value, methods) {
  if (value === undefined || value === '') value = 'Standard Free Delivery in Udgir';
  if (typeof value !== 'string') return null;
  const label = value.trim();
  if (['Standard Free Delivery in Udgir', 'Express 2-Hour Delivery in Udgir', 'Standard Delivery', 'Home Delivery'].includes(label))
    return methods.homeDelivery ? label : null;
  if (/^(?:Pickup|Store Pickup(?: at [^\r\n]+)?)$/.test(label))
    return methods.pickup ? label.slice(0, 140) : null;
  return null;
}
module.exports = {allowedDelivery};
