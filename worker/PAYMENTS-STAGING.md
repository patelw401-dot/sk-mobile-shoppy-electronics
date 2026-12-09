# Test payment implementation (work in progress)

This change is disabled unless the Worker has `ENABLE_TEST_PAYMENTS=true`, the staging orders switch is on, the exact staging Firebase project and database are configured, and the Razorpay key ID has the test prefix. Never enable it in production. No secrets belong in this repository.

The server creates a stock-reserving order with payment method `Razorpay Test` and status `Payment Pending`. An authenticated owner calls `/payments/create` with the order ID; the amount comes from the order. `/payments/verify` takes `orderId`, `paymentId` and `signature`. Only a valid signature and a matching captured provider payment transitions the order to `Order Placed`. Capture is not bank settlement.

This is not ready to deploy: there is no Android checkout, automated expiry, refund/cancellation workflow or operator reconciliation procedure. An ambiguous order-creation response can recover a unique exact provider receipt but never triggers a second creation. If no unique result is found, it remains unresolved. Pending orders retain stock after provider creation begins; only an order with no provider creation claim can be cancelled. Do not turn on the payment flag until these issues are addressed and the full staging flow has been tested.

## Deployment hazard

At the time of review, the Cloudflare dashboard's build was triggered from `main` but fetched the current `feature/cloudflare-backend` branch before deploying. Therefore a later build can deploy an unreviewed branch tip, and its triggering commit does not identify the code deployed. Align the build trigger and deploy command to the same immutable reviewed revision, or disable that build and use one controlled deployment path. Dashboard configuration must be checked separately; changing this file alone does not fix it. Confirm the payment feature flag is absent or `false` in the target environment, and account for `--keep-vars` preserving existing values. Always specify the staging Firebase project explicitly: the Firebase CLI default in this repository is production.
