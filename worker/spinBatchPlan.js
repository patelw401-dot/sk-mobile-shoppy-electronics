// Offline planning utility only. Not imported by any live route.
// Never send a future batch plan or premium position to clients.
// A production implementation needs an atomic persisted batch and claim ledger.
function secureInt(max) {
  if (!Number.isSafeInteger(max) || max < 1 || max > 100) throw new Error('Invalid bound');
  const limit = 256 - (256 % max);
  const bytes = new Uint8Array(1);
  do { globalThis.crypto.getRandomValues(bytes); } while (bytes[0] >= limit);
  return bytes[0] % max;
}
export function createSpinBatchPlan(randomInt = secureInt) {
  const draw = max => {
    const result = randomInt(max);
    if (!Number.isInteger(result) || result < 0 || result >= max) throw new Error('Invalid random result');
    return result;
  };
  const premiumSlot = draw(100);
  return Object.freeze(Array.from({length: 100}, (_, index) =>
    index === premiumSlot ? 0 : 1 + draw(6)));
}
