export class CustomerBlocked extends Error {
  constructor() {
    super("This account is blocked from new requests. Contact SK Mobile.");
  }
}

// Always check inside the same transaction as the new business action.
// Reading history, refunds and fulfillment of captured payments must still work.
export async function requireActiveCustomer(get, uid) {
  if (await get("customerBlocks",uid)) throw new CustomerBlocked();
}
