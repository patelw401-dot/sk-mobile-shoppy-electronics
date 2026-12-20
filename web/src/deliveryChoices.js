const enabled = flag => flag === undefined || flag === true || flag === 'true' || flag === 1;

export function deliveryChoices(info) {
  const choices = [];
  if (enabled(info.homeDeliveryAvailable)) {
    choices.push('Standard Free Delivery in Udgir', 'Express 2-Hour Delivery in Udgir');
  }
  if (enabled(info.pickupAvailable)) choices.push('Store Pickup at ' + info.shopName);
  return choices;
}
